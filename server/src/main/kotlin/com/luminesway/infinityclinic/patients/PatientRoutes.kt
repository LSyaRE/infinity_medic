package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.agenda.moveAppointments
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.visibleClinics
import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.ErasureRequests
import com.luminesway.infinityclinic.PatientClinical
import com.luminesway.infinityclinic.PatientClinicalVersions
import com.luminesway.infinityclinic.PatientVersions
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.consultations.SyncedEdit
import com.luminesway.infinityclinic.consultations.syncedEdit
import io.ktor.server.plugins.BadRequestException
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.max
import org.jetbrains.exposed.v1.jdbc.select
import com.luminesway.infinityclinic.requireValidUids
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.ACCESS_LOG_BATCH
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.ACCESS_LOG_PAGE
import com.luminesway.infinityclinic.audit.AccessLogImport
import com.luminesway.infinityclinic.audit.AccessLogImported
import com.luminesway.infinityclinic.audit.AccessLogLine
import com.luminesway.infinityclinic.audit.accessLinesAfter
import com.luminesway.infinityclinic.audit.accessLogOf
import com.luminesway.infinityclinic.audit.importAccessLines
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.logSyncPull
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.owner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.jetbrains.exposed.v1.jdbc.insert
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * R-32: the contact part of [PatientService.eraseContact]: clears [document]'s contact ([CONTACT_FIELDS]) in
 * [clinicId] from the live row and from every [PatientVersions] row, and marks it erased at [at]. Idempotent, and does
 * nothing if there is no such patient. Call it inside a transaction.
 */
internal fun clearContact(clinicId: Long, document: String, at: Long) {
    // A16: [document] may be an earlier one; the versions of every document the patient had are cleared.
    val key = patientKey(listOf(clinicId), document, deleted = null) ?: return
    Patients.update({ Patients.uid eq key.uid }) {
        for (column in listOf(phone, email, address, emergencyName, emergencyRelation, emergencyPhone)) it[column] = null
        it[contactErasedAt] = at
    }
    val versions = { (PatientVersions.clinicId eq key.clinicId) and (PatientVersions.document inList key.documents) }
    for (row in PatientVersions.selectAll().where(versions).toList()) {
        val data = JsonObject(Json.parseToJsonElement(row[PatientVersions.data]).jsonObject - CONTACT_FIELDS.toSet())
        PatientVersions.update({
            (PatientVersions.clinicId eq key.clinicId) and (PatientVersions.document eq row[PatientVersions.document]) and
                (PatientVersions.version eq row[PatientVersions.version])
        }) {
            it[PatientVersions.data] = data.toString()
        }
    }
}

/**
 * R-32, R-23: after a backup is restored, answers again every erasure request in [requests] (rows of
 * [ErasureRequests] read from the database being replaced), so a backup taken before a request doesn't bring the
 * contact back. Requests missing from [db] are copied into it, so the next restore carries them too. Nothing new is
 * logged: the request's own ERASE_CONTACT line is carried over with the rest of the log (R-22,
 * [com.luminesway.infinityclinic.audit.carryOverAccessLog]).
 */
internal fun reapplyErasures(db: Database, requests: List<ResultRow>) = transaction(db) {
    for (r in requests.sortedBy { it[ErasureRequests.at] }) {
        val clinicId = r[ErasureRequests.clinicId]
        val document = r[ErasureRequests.document]
        val at = r[ErasureRequests.at]
        val known = ErasureRequests.selectAll().where {
            (ErasureRequests.clinicId eq clinicId) and (ErasureRequests.document eq document) and (ErasureRequests.at eq at)
        }.any()
        if (!known) ErasureRequests.insert {
            it[ErasureRequests.clinicId] = clinicId
            it[ErasureRequests.document] = document
            it[requestedBy] = r[ErasureRequests.requestedBy]
            it[ErasureRequests.at] = at
        }
        clearContact(clinicId, document, at)
    }
}

/** [anchor]: the access log's checkpoints, so a clinic's log is verified from its latest one (F6, R-22). */
class PatientService(private val db: Database, private val anchor: AccessLogAnchor? = null) {

    /**
     * Live patients of [clinicIds], newest first like the app's table; with [branchId], only that branch's. Logs, in the
     * same transaction and under [clinicId], who listed (R-22): one LIST per call, or for sync's [full] list at most one
     * SYNC_PULL with an empty document per account, clinic and day ([logSyncPull]). With [limit], only that page from
     * [offset] (A05); without it, every patient.
     */
    fun list(
        clinicIds: List<Long>, by: String, clinicId: Long, full: Boolean, branchId: Long? = null, offset: Long = 0, limit: Int? = null,
    ): List<PatientSummary> = transaction(db) {
        if (full) logSyncPull(by, clinicId, "") else logAccess(by, clinicId, "", AccessAction.LIST)
        val query = patientRows.selectAll().where {
            val live = (Patients.clinicId inList clinicIds) and Patients.deletedAt.isNull()
            if (branchId == null) live else live and (Patients.branchId eq branchId)
        }.orderBy(Patients.createdAt to SortOrder.DESC, Patients.document to SortOrder.DESC) // document: stable pages on ties
        if (limit != null) query.limit(limit).offset(offset)
        query.map(::toPatient)
    }

    /**
     * Opens one live patient's record among [clinicIds] (the clinics the caller sees), logging a READ by [by] under
     * the patient's own clinic (R-22). Null, and nothing logged, if there is no such patient.
     */
    fun get(clinicIds: List<Long>, document: String, by: String): PatientSummary? = transaction(db) {
        val patient = live(clinicIds, document) ?: return@transaction null
        logAccess(by, patient.clinicId, patient.document, AccessAction.READ)
        patient
    }

    /**
     * R-08: logs that [by] was shown the name of a live patient among [clinicIds] that lists show by document
     * (REVEAL_NAME, R-22), under the patient's own clinic, and returns the patient. Null, and nothing logged, if there
     * is no such patient.
     */
    fun revealName(clinicIds: List<Long>, document: String, by: String): PatientSummary? = transaction(db) {
        val patient = live(clinicIds, document) ?: return@transaction null
        logAccess(by, patient.clinicId, patient.document, AccessAction.REVEAL_NAME)
        patient
    }

    /**
     * R-12: the replaced versions of a live patient among [clinicIds], identification and clinical (R-14) together,
     * newest first; who may see the clinical ones is the route's call (R-21). Logged as a READ by [by] (R-22).
     * Null, and nothing logged, if there is no such patient. A16: those of every document it has had.
     */
    fun versions(clinicIds: List<Long>, document: String, by: String): List<PatientVersion>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val patient = live(clinicIds, document) ?: return@transaction null
        val identification = PatientVersions.selectAll()
            .where { (PatientVersions.clinicId eq patient.clinicId) and (PatientVersions.document inList key.documents) }
            .mapNotNull { r ->
                // ponytail: a row not even storedVersion can read is left out rather than failing the whole history.
                val data = runCatching { storedVersion(r[PatientVersions.data]) }.getOrNull() ?: return@mapNotNull null
                PatientVersion(
                    r[PatientVersions.version], data, r[PatientVersions.replacedBy], r[PatientVersions.replacedAt],
                    viaSync = r[PatientVersions.viaSync], receivedAt = r[PatientVersions.receivedAt],
                )
            }
        val clinical = PatientClinicalVersions.selectAll()
            .where { (PatientClinicalVersions.clinicId eq patient.clinicId) and (PatientClinicalVersions.document inList key.documents) }
            .map { r ->
                val data = patient.copy(
                    bloodType = r[PatientClinicalVersions.bloodType], allergies = r[PatientClinicalVersions.allergies],
                    conditions = r[PatientClinicalVersions.conditions], medications = r[PatientClinicalVersions.medications],
                    catastrophic = r[PatientClinicalVersions.catastrophic],
                    noKnownAllergies = r[PatientClinicalVersions.noKnownAllergies],
                )
                PatientVersion(
                    r[PatientClinicalVersions.version], data, r[PatientClinicalVersions.replacedBy], r[PatientClinicalVersions.replacedAt],
                    clinical = true, viaSync = r[PatientClinicalVersions.viaSync], receivedAt = r[PatientClinicalVersions.receivedAt],
                )
            }
        logAccess(by, patient.clinicId, patient.document, AccessAction.READ)
        (identification + clinical).sortedWith(compareByDescending<PatientVersion> { it.replacedAt }.thenByDescending { it.version })
    }

    /**
     * R-06: whether the live patient of [clinicId] is stored without the legal representative it needs today (a record
     * from before R-06); null if there is no such patient. Not logged (R-22): nothing of the record is shown.
     */
    /** A16: the live patient of [clinicId] with current or earlier [document], as stored; not logged (the route then is). */
    fun current(clinicId: Long, document: String): PatientSummary? = transaction(db) { find(clinicId, document, deleted = false) }

    fun lacksRepresentative(clinicId: Long, document: String): Boolean? = transaction(db) {
        find(clinicId, document, deleted = false)?.missingRepresentative(today())
    }

    /** A16: by its current or an earlier document. */
    private fun live(clinicIds: List<Long>, document: String): PatientSummary? =
        patientKey(clinicIds, document)?.let { patientRows.selectAll().where { Patients.uid eq it.uid }.single().let(::toPatient) }

    /** A16 (R-03): the patient with [uid] among [clinicIds], live; null if none. For a create sent again. */
    fun byUid(clinicIds: List<Long>, uid: String): PatientSummary? = transaction(db) {
        patientRows.selectAll().where { (Patients.uid eq uid) and (Patients.clinicId inList clinicIds) and Patients.deletedAt.isNull() }
            .singleOrNull()?.let(::toPatient)
    }

    /** A16 (R-03): whether [document] was ever a patient's among [clinicIds]: a document stays reserved for good. */
    fun documentTaken(clinicIds: List<Long>, document: String): Boolean = transaction(db) { isDocumentTaken(clinicIds, document) }

    /**
     * Stores an already validated, cleaned patient in [clinicId]. Returns its uid, or null if the document is taken
     * there or in any clinic of [sharedWith] (the clinics that share patients with it): R-03, one record number per
     * patient. A16: a document any patient ever had stays taken ([PatientDocuments]), and so does [PatientSummary.uid].
     */
    fun create(clinicId: Long, p: PatientSummary, by: String, sharedWith: List<Long> = listOf(clinicId)): String? = transaction(db) {
        val uid = p.uid ?: newUid()
        if (isDocumentTaken(sharedWith, p.document) || !Patients.selectAll().where { Patients.uid eq uid }.empty()) {
            return@transaction null
        }
        val now = System.currentTimeMillis()
        // INSERT OR IGNORE on the primary key: a duplicate document can't slip in between a check and the insert.
        val created = Patients.insertIgnore {
            it[Patients.uid] = uid
            it[Patients.clinicId] = clinicId
            it[document] = p.document
            it[documentType] = p.documentType?.name
            it.setNames(p)
            it[birthDate] = p.birthDate.toString()
            it[sex] = p.sex?.name
            it[phone] = p.phone
            it[email] = p.email
            it[address] = p.address
            it[emergencyName] = p.emergencyName
            it[emergencyRelation] = p.emergencyRelation
            it[emergencyPhone] = p.emergencyPhone
            it.setRepresentative(p)
            it[branchId] = p.branchId
            it[createdAt] = now
            it[updatedBy] = by
            it[updatedAt] = now
        }.insertedCount == 1
        if (created) {
            reserveDocument(clinicId, p.document, p.documentType, uid, by, now)
            // Always a row, even empty: a later change then has a replaced version to keep (R-12), see setClinical.
            PatientClinical.insert {
                it[PatientClinical.clinicId] = clinicId
                it[PatientClinical.document] = p.document
                it.setClinicalValues(p)
            }
            logAccess(by, clinicId, p.document, AccessAction.CREATE) // R-22
        }
        uid.takeIf { created }
    }

    /**
     * Replaces the details of a live patient of [clinicId] with [p] (already validated and cleaned), keeping the
     * version it replaces in [PatientVersions] (R-12). Branch and creation date never change. If no
     * identification field changes (say only [PatientSummary.catastrophic] did) nothing is kept there: it would be
     * an identical copy, an entry without changes in the history.
     * The clinical fields are stored apart (R-14, see [setClinical]); with [keepClinical] (R-21: staff who don't see
     * it) they stay as they were. Returns the patient as stored, or null if there is no such live patient.
     * The UPDATE line (R-22) is logged only when a version was stored: a save that changes nothing changed no record.
     *
     * A16 (R-02, R-12): [document] may be the current or an earlier one. A different [PatientSummary.document] in [p]
     * corrects it: the new one is reserved in [PatientDocuments] (check [documentTaken] first), the replaced version
     * keeps the old one, the live rows ([Patients], [PatientClinical]) move to the new one, and the log gets an UPDATE
     * with the new one plus a DOCUMENT_CHANGED with the old (R-22). Clinical records keep the document they were
     * written with and are still found through the patient's documents.
     *
     * A10 (R-11): with [edit] (a sync's declared edit, see syncedEdit) the versions it stores carry its author and time,
     * marked as synced with the time they arrived; a time before the patient's newest stored version would reorder the
     * history and is a [BadRequestException]. The UPDATE line keeps [by] and the server's clock (R-22).
     * ponytail: only the last edit between two syncs travels; earlier ones stay in the other server's history.
     */
    fun update(
        clinicId: Long, document: String, p: PatientSummary, by: String, keepClinical: Boolean = false, edit: SyncedEdit? = null,
    ): PatientSummary? = transaction(db) {
        val current = find(clinicId, document, deleted = false) ?: return@transaction null
        val old = current.document
        if (edit != null) {
            val documents = documentsOf(clinicId, old)
            val newest = listOfNotNull(
                PatientVersions.select(PatientVersions.replacedAt.max())
                    .where { (PatientVersions.clinicId eq clinicId) and (PatientVersions.document inList documents) }.single()[PatientVersions.replacedAt.max()],
                PatientClinicalVersions.select(PatientClinicalVersions.replacedAt.max())
                    .where { (PatientClinicalVersions.clinicId eq clinicId) and (PatientClinicalVersions.document inList documents) }.single()[PatientClinicalVersions.replacedAt.max()],
            ).maxOrNull()
            if (newest != null && edit.at < newest) throw BadRequestException("$SYNC_EDITED_AT_HEADER before the stored history")
        }
        val where = { (Patients.clinicId eq clinicId) and (Patients.document eq old) }
        val version = Patients.selectAll().where(where).single()[Patients.version]
        // What the Patients row will hold, compared without the clinical fields (R-14: those are versioned in setClinical).
        val next = p.copy(
            branchId = current.branchId, branchName = current.branchName, uid = current.uid,
            clinicId = current.clinicId, contactErasedAt = current.contactErasedAt, catastrophic = current.catastrophic,
            updatedBy = current.updatedBy, updatedAt = current.updatedAt,
        )
        val personalChanged = next.withoutClinical() != current.withoutClinical()
        val now = System.currentTimeMillis()
        if (personalChanged) {
            PatientVersions.insert {
                it[PatientVersions.clinicId] = clinicId
                it[PatientVersions.document] = old
                it[PatientVersions.version] = version
                it[data] = Json.encodeToString(current.withoutClinical()) // R-14: clinical history is kept apart, below
                it.replaced(by, now, edit, PatientVersions.replacedBy, PatientVersions.replacedAt, PatientVersions.viaSync, PatientVersions.receivedAt)
            }
            if (p.document != old) {
                reserveDocument(clinicId, p.document, p.documentType, current.uid!!, by, now)
                PatientClinical.update({ (PatientClinical.clinicId eq clinicId) and (PatientClinical.document eq old) }) { it[PatientClinical.document] = p.document }
                moveAppointments(clinicId, old, p.document) // F8: administrative, they follow the live document
            }
            Patients.update(where) {
                it[Patients.document] = p.document
                it.setNames(p)
                it[Patients.documentType] = p.documentType?.name
                it[birthDate] = p.birthDate.toString()
                it[sex] = p.sex?.name
                it[phone] = p.phone
                it[email] = p.email
                it[address] = p.address
                it[emergencyName] = p.emergencyName
                it[emergencyRelation] = p.emergencyRelation
                it[emergencyPhone] = p.emergencyPhone
                it.setRepresentative(p)
                it[Patients.version] = version + 1
            }
        }
        val document = next.document
        val clinicalChanged = !keepClinical && setClinical(clinicId, document, p, by, now, edit)
        if (personalChanged || clinicalChanged) {
            Patients.update({ (Patients.clinicId eq clinicId) and (Patients.document eq document) }) {
                it[updatedBy] = edit?.by ?: by
                it[updatedAt] = edit?.at ?: now
            }
            logAccess(by, clinicId, document, AccessAction.UPDATE) // R-22
        }
        if (document != old) logAccess(by, clinicId, old, AccessAction.DOCUMENT_CHANGED)
        find(clinicId, document, deleted = false)
    }

    /** Soft delete of a patient of [clinicId]. Returns it as it was, or null if there is no such (live) patient. */
    fun delete(clinicId: Long, document: String, by: String): PatientSummary? = transaction(db) {
        val patient = find(clinicId, document, deleted = false) ?: return@transaction null
        Patients.update({ Patients.uid eq patient.uid!! }) { it[deletedAt] = System.currentTimeMillis() }
        logAccess(by, clinicId, patient.document, AccessAction.DELETE) // R-22
        patient
    }

    /**
     * R-32 (LOPDP arts. 15 and 18): answers a live patient's data erasure request. Their contact ([CONTACT_FIELDS])
     * goes, from the live row and from every version kept in [PatientVersions]: contact isn't a clinical record, so
     * R-12 doesn't keep it, and an old version must not bring it back in the history or an export (R-33, R-41). The
     * erasure itself adds no version. Identification, the legal representative and the clinical data
     * ([PatientClinical] and its versions) stay: the law requires them. The request is kept in [ErasureRequests] and
     * logged as ERASE_CONTACT (R-22), in the same transaction. Not undoable. Null if there is no such live patient.
     */
    fun eraseContact(clinicId: Long, document: String, by: String): PatientSummary? = transaction(db) {
        val document = (live(listOf(clinicId), document) ?: return@transaction null).document
        val now = System.currentTimeMillis()
        clearContact(clinicId, document, now)
        ErasureRequests.insert {
            it[ErasureRequests.clinicId] = clinicId
            it[ErasureRequests.document] = document
            it[requestedBy] = by
            it[at] = now
        }
        logAccess(by, clinicId, document, AccessAction.ERASE_CONTACT, now) // R-22
        live(listOf(clinicId), document)
    }

    /** Undoes [delete]. Null if there is no such deleted patient. */
    fun restore(clinicId: Long, document: String, by: String): PatientSummary? = transaction(db) {
        val patient = find(clinicId, document, deleted = true) ?: return@transaction null
        Patients.update({ Patients.uid eq patient.uid!! }) { it[deletedAt] = null }
        logAccess(by, clinicId, patient.document, AccessAction.RESTORE) // R-22
        find(clinicId, document, deleted = false)
    }

    /** A page of [clinicId]'s access log (R-22, F6: see [accessLogOf]); who may read it is the route's call. */
    fun accessLog(clinicId: Long, before: Long? = null, limit: Int = ACCESS_LOG_PAGE): AccessLog {
        val log = accessLogOf(db, clinicId, anchor, before, limit)
        // A16 (R-02): a line about a document corrected since then also says which one the patient has now.
        val now = transaction(db) {
            log.entries.map { it.document }.filter { it.isNotEmpty() }.distinct()
                .associateWith { d -> patientKey(listOf(clinicId), d, deleted = null)?.document }
        }
        return log.copy(entries = log.entries.map { e -> e.copy(currentDocument = now[e.document]?.takeIf { it != e.document }) })
    }

    /** R-22 (A04): see [accessLinesAfter]. */
    fun accessLines(clinicId: Long, after: String?): List<AccessLogLine> = transaction(db) { accessLinesAfter(clinicId, after) }

    /** R-22 (A04): see [importAccessLines]. */
    fun importAccessLog(clinicId: Long, batch: AccessLogImport): String? =
        transaction(db) { importAccessLines(clinicId, batch.nodeId, batch.lines) }

    /** Patients with their branch and, joined from [PatientClinical], their clinical data (R-14). Also used by the export (R-33). */
    internal val patientRows
        get() = Patients.join(Branches, JoinType.LEFT, Patients.branchId, Branches.id)
            .join(PatientClinical, JoinType.LEFT, additionalConstraint = {
                (Patients.clinicId eq PatientClinical.clinicId) and (Patients.document eq PatientClinical.document)
            })

    /**
     * R-14: stores [p]'s clinical fields in [PatientClinical]. Nothing is written if they didn't change; otherwise the
     * values they replace are kept in [PatientClinicalVersions] with [by] and the time (R-11, R-12). A patient
     * without a row (created before [create] always wrote one) counts as having had empty clinical data, so its
     * first change is kept as a version too and shows in the history. Returns whether anything changed.
     */
    private fun setClinical(clinicId: Long, document: String, p: PatientSummary, by: String, now: Long, edit: SyncedEdit?): Boolean {
        val where = { (PatientClinical.clinicId eq clinicId) and (PatientClinical.document eq document) }
        if (PatientClinical.selectAll().where(where).empty()) {
            PatientClinical.insert {
                it[PatientClinical.clinicId] = clinicId
                it[PatientClinical.document] = document
            }
        }
        val old = PatientClinical.selectAll().where(where).single()
        val oldValues = listOf(old[PatientClinical.bloodType], old[PatientClinical.allergies], old[PatientClinical.conditions], old[PatientClinical.medications], old[PatientClinical.catastrophic], old[PatientClinical.noKnownAllergies])
        val newValues = listOf(p.bloodType, p.allergies, p.conditions, p.medications, p.catastrophic, p.noKnownAllergies)
        if (newValues == oldValues) return false
        PatientClinicalVersions.insert {
            it[PatientClinicalVersions.clinicId] = clinicId
            it[PatientClinicalVersions.document] = document
            it[version] = old[PatientClinical.version]
            it[bloodType] = old[PatientClinical.bloodType]
            it[allergies] = old[PatientClinical.allergies]
            it[conditions] = old[PatientClinical.conditions]
            it[medications] = old[PatientClinical.medications]
            it[catastrophic] = old[PatientClinical.catastrophic]
            it[noKnownAllergies] = old[PatientClinical.noKnownAllergies]
            it.replaced(by, now, edit, replacedBy, replacedAt, viaSync, receivedAt)
        }
        PatientClinical.update(where) {
            it.setClinicalValues(p)
            it[version] = old[PatientClinical.version] + 1
        }
        return true
    }

    /** Who replaced a version and when (R-11): [by] now, or the [edit] a sync declared, marked with when it arrived (A10). */
    private fun UpdateBuilder<*>.replaced(
        by: String, now: Long, edit: SyncedEdit?,
        byColumn: Column<String>, atColumn: Column<Long>, viaSyncColumn: Column<Boolean>, receivedAtColumn: Column<Long?>,
    ) {
        this[byColumn] = edit?.by ?: by
        this[atColumn] = edit?.at ?: now
        this[viaSyncColumn] = edit != null
        this[receivedAtColumn] = now.takeIf { edit != null }
    }

    private fun UpdateBuilder<*>.setClinicalValues(p: PatientSummary) {
        this[PatientClinical.bloodType] = p.bloodType
        this[PatientClinical.allergies] = p.allergies
        this[PatientClinical.conditions] = p.conditions
        this[PatientClinical.medications] = p.medications
        this[PatientClinical.catastrophic] = p.catastrophic
        this[PatientClinical.noKnownAllergies] = p.noKnownAllergies
    }

    /** A16: by its current or an earlier document. */
    private fun find(clinicId: Long, document: String, deleted: Boolean): PatientSummary? =
        patientKey(listOf(clinicId), document, deleted)?.let { patientRows.selectAll().where { Patients.uid eq it.uid }.single().let(::toPatient) }

    private fun UpdateBuilder<*>.setNames(p: PatientSummary) {
        this[Patients.firstSurname] = p.firstSurname
        this[Patients.secondSurname] = p.secondSurname
        this[Patients.firstName] = p.firstName
        this[Patients.middleName] = p.middleName
        this[Patients.nameNeedsReview] = p.nameNeedsReview
    }

    /** R-06. */
    private fun UpdateBuilder<*>.setRepresentative(p: PatientSummary) {
        this[Patients.legallyIncapable] = p.legallyIncapable
        this[Patients.representativeName] = p.representativeName
        this[Patients.representativeDocument] = p.representativeDocument
        this[Patients.representativeRelation] = p.representativeRelation
        this[Patients.representativePhone] = p.representativePhone
        this[Patients.representativeDocumentType] = p.representativeDocumentType?.name // F3, R-02
    }

    internal fun toPatient(r: ResultRow) = PatientSummary(
        firstSurname = r[Patients.firstSurname],
        secondSurname = r[Patients.secondSurname],
        firstName = r[Patients.firstName],
        middleName = r[Patients.middleName],
        nameNeedsReview = r[Patients.nameNeedsReview],
        document = r[Patients.document],
        documentType = r[Patients.documentType]?.let(DocumentType::valueOf),
        birthDate = LocalDate.parse(r[Patients.birthDate]),
        sex = r[Patients.sex]?.let(Sex::valueOf),
        phone = r[Patients.phone],
        email = r[Patients.email],
        address = r[Patients.address],
        emergencyName = r[Patients.emergencyName],
        emergencyRelation = r[Patients.emergencyRelation],
        emergencyPhone = r[Patients.emergencyPhone],
        legallyIncapable = r[Patients.legallyIncapable],
        representativeName = r[Patients.representativeName],
        representativeDocument = r[Patients.representativeDocument],
        representativeRelation = r[Patients.representativeRelation],
        representativePhone = r[Patients.representativePhone],
        representativeDocumentType = r[Patients.representativeDocumentType]?.let(DocumentType::valueOf),
        bloodType = r.getOrNull(PatientClinical.bloodType),
        allergies = r.getOrNull(PatientClinical.allergies),
        conditions = r.getOrNull(PatientClinical.conditions),
        medications = r.getOrNull(PatientClinical.medications),
        catastrophic = r.getOrNull(PatientClinical.catastrophic) ?: false,
        noKnownAllergies = r.getOrNull(PatientClinical.noKnownAllergies) ?: false,
        branchId = r[Patients.branchId],
        branchName = r.getOrNull(Branches.name),
        clinicId = r[Patients.clinicId],
        contactErasedAt = r[Patients.contactErasedAt],
        uid = r[Patients.uid],
        updatedBy = r[Patients.updatedBy],
        updatedAt = r[Patients.updatedAt],
    )
}

private val lenientJson = Json { ignoreUnknownKeys = true }

/**
 * A [PatientVersions] row's JSON as a patient. Tolerates old rows: from before R-01 they carry one `"name"`, which goes
 * whole into the first name flagged for review, as the migration did with live patients; from before R-14 they still
 * carry clinical fields, which the route hides like any others (R-21).
 */
internal fun storedVersion(data: String): PatientSummary {
    val json = lenientJson.parseToJsonElement(data).jsonObject
    val named = if ("firstName" in json) json else JsonObject(
        json + mapOf("firstSurname" to JsonPrimitive(""), "firstName" to (json["name"] ?: JsonPrimitive("")), "nameNeedsReview" to JsonPrimitive(true)),
    )
    return lenientJson.decodeFromJsonElement(PatientSummary.serializer(), named)
}

/**
 * R-21: the one gate for clinical data. Patient routes answer through [shown] and receive through [receivePatient],
 * so staff outside the health chain ([StaffType.seesClinical] false) neither get nor write clinical fields. Clinical
 * routes sit inside [clinical], which checks it once (A11).
 */
internal val Clinic.seesClinical: Boolean get() = myStaffType.seesClinical

private fun Clinic.shown(p: PatientSummary): PatientSummary = if (seesClinical) p else p.withoutClinical()

/** The most patients one page of the list may ask for (A05). */
const val MAX_PAGE = 1000

/**
 * A05: the list's optional `offset` (default 0) and `limit` (none: the whole list). Null, for a 400, if `limit` isn't
 * in 1..[MAX_PAGE] or `offset` isn't a number from 0.
 */
internal fun parsePage(query: Parameters): Pair<Long, Int?>? {
    val offset = query["offset"]?.let { it.toLongOrNull()?.takeIf { o -> o >= 0 } ?: return null } ?: 0
    val limit = query["limit"]?.let { it.toIntOrNull()?.takeIf { l -> l in 1..MAX_PAGE } ?: return null }
    return offset to limit
}

/**
 * The sent patient, cleaned; null after answering 403 if [clinic]'s caller may not write the clinical fields it carries.
 * R-08: [PatientSummary.catastrophic] comes back to them in every patient, so it isn't refused but dropped: on
 * creation it starts unmarked, on update [PatientService.update] keeps the stored one.
 */
private suspend fun ApplicationCall.receivePatient(clinic: Clinic): PatientSummary? {
    val sent = receive<PatientSummary>().cleaned()
    if (clinic.seesClinical) return sent
    if (sent.hasClinical) {
        respond(HttpStatusCode.Forbidden)
        return null
    }
    return sent.copy(catastrophic = false)
}

/**
 * Mounted inside [clinicScope]: [clinic] is the caller's clinic and [visibleClinics] the clinics whose patients it may
 * see (itself, or every sharing clinic of the account).
 */
fun Route.patientRoutes(service: PatientService) {
    // R-22: only the administrator reads who opened what. F6: in pages, `?before=<id>&limit=<1..500>` (200 by default,
    // a limit out of range goes to the edge); a value that isn't a number is a 400.
    get("/access-log") {
        val clinic = call.clinic.takeIf { it.isAdmin } ?: return@get call.respond(HttpStatusCode.NotFound)
        val q = call.request.queryParameters
        val before = q["before"]?.let { it.toLongOrNull() ?: return@get call.respond(HttpStatusCode.BadRequest) }
        val limit = q["limit"]?.let { it.toIntOrNull() ?: return@get call.respond(HttpStatusCode.BadRequest) } ?: ACCESS_LOG_PAGE
        call.respond(service.accessLog(clinic.id, before, limit.coerceIn(1, 500)))
    }
    // R-22 (A04): the desktop sync reads its own log oldest first (reading it logs nothing) and uploads it to the
    // central server; administrator only, like the log itself.
    get("/access-log/lines") {
        val clinic = call.clinic.takeIf { it.isAdmin } ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(service.accessLines(clinic.id, call.request.queryParameters["after"]))
    }
    post("/access-log/import") {
        val clinic = call.clinic.takeIf { it.isAdmin } ?: return@post call.respond(HttpStatusCode.NotFound)
        val sent = call.receive<AccessLogImport>()
        if (runCatching { java.util.UUID.fromString(sent.nodeId) }.isFailure || sent.lines.size > ACCESS_LOG_BATCH)
            return@post call.respond(HttpStatusCode.BadRequest)
        call.respond(AccessLogImported(service.importAccessLog(clinic.id, sent)))
    }
    route("/patients") {
        // F1 T5: the list is a list view, without clinical data or catastrophic names (R-08, R-21), and each call leaves a
        // LIST line (R-22); opening a record is a READ. `?full=1` is sync's: whole records, clinical only for those who
        // see it, and at most one SYNC_PULL a day. The administrator gets the clinic and its sharing pool, like the list;
        // anyone else only its own branch, which is all its sync uses. Never 403: that would cut a member's sync.
        // A05: optional `offset`/`limit` pages either; each page is a call of its own for the log.
        // ponytail: the app still loads the whole list; page it in the app with server-side search when a clinic passes ~5k patients (A09)
        get {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val (offset, limit) = parsePage(call.request.queryParameters) ?: return@get call.respond(HttpStatusCode.BadRequest)
            val patients = when {
                call.request.queryParameters["full"] != "1" ->
                    service.list(visible, call.owner, clinic.id, full = false, offset = offset, limit = limit).map { clinic.shown(it).listed() }
                clinic.isAdmin -> service.list(visible, call.owner, clinic.id, full = true, offset = offset, limit = limit).map(clinic::shown)
                clinic.myBranchId == null -> emptyList()
                else -> service.list(listOf(clinic.id), call.owner, clinic.id, full = true, clinic.myBranchId, offset, limit).map(clinic::shown)
            }
            call.respond(patients)
        }
        get("/{document}") {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val document = call.parameters["document"].orEmpty()
            call.respond(clinic.shown(service.get(visible, document, call.owner) ?: return@get call.respond(HttpStatusCode.NotFound)))
        }
        post {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val branchIds = clinic.branches.mapTo(HashSet()) { it.id }
            // Without branches there is none to record, whatever the app sent.
            val sent = call.receivePatient(clinic) ?: return@post
            // Heads and workers register in their own branch, whatever the app sent; the administrator picks.
            val received = if (clinic.isAdmin) sent else sent.copy(branchId = clinic.myBranchId)
            val patient = received.copy(
                branchId = received.branchId.takeIf { it in branchIds },
                branchName = clinic.branches.firstOrNull { it.id == received.branchId }?.name,
            )
            // Duplicates (here or in a sharing clinic, R-03) are left to create, so only shape problems are checked here.
            // R-06 (C24): a new minor needs a representative; a sync copy of an existing record from before R-06 doesn't.
            // R-06 (C24), F1 T6: honoured for whoever may register the patient here, members included, since their sync
            // copies too. ponytail: the server can't prove the patient exists elsewhere; the CREATE line keeps who sent
            // it, and the app asks for the representative on the first edit.
            val syncCopy = call.request.headers[SYNC_COPY_HEADER] == "1"
            requireValidUids(received.uid)
            val errors = received.validate(existingDocuments = emptySet(), today = today(), branchIds = branchIds, representativeRequired = !syncCopy)
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            // A08, A16: the same patient sent again (a retry, a double click) answers the stored one.
            received.uid?.let { service.byUid(visible, it) }?.let { return@post call.respond(clinic.shown(it)) }
            val uid = service.create(clinic.id, patient, call.owner, sharedWith = visible)
                ?: return@post call.respond(HttpStatusCode.Conflict, listOf(PatientError.DOCUMENT_TAKEN.name))
            call.respond(HttpStatusCode.Created, clinic.shown(service.byUid(visible, uid) ?: patient.copy(clinicId = clinic.id, uid = uid)))
        }
        // Any role may edit (it works with patients): the replaced version is kept (R-12) with who replaced it (R-11).
        put("/{document}") {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val document = call.parameters["document"].orEmpty()
            val received = call.receivePatient(clinic) ?: return@put
            // A16 (R-02): a different document in the body corrects it; one any patient ever had is taken (R-03).
            val current = service.current(clinic.id, document) ?: return@put call.respond(HttpStatusCode.NotFound)
            val sent = received.copy(document = received.document.ifBlank { current.document })
            if (sent.document != current.document) {
                val wrong = documentChangeErrors(current.documentType, sent.documentType)
                if (wrong.isNotEmpty()) return@put call.respond(HttpStatusCode.BadRequest, wrong.map { it.name })
                if (service.documentTaken(visible, sent.document)) return@put call.respond(HttpStatusCode.Conflict, listOf(PatientError.DOCUMENT_TAKEN.name))
            }
            // R-06 (C24): an update can't leave a minor or incapable patient without a representative, unless the stored
            // record already lacked one (from before R-06): that one stays saveable, so sync and other changes (say the
            // catastrophic mark) keep working, until someone fills it in from the app's form, which asks for it.
            val required = service.lacksRepresentative(clinic.id, document) != true
            val errors = sent.validate(existingDocuments = emptySet(), today = today(), representativeRequired = required)
            if (errors.isNotEmpty()) return@put call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            val edit = call.syncedEdit() // A10 (R-11): a sync's declared author and time; 400 if not the caller's own
            val stored = service.update(clinic.id, document, sent, call.owner, keepClinical = !clinic.seesClinical, edit = edit)
            call.respond(clinic.shown(stored ?: return@put call.respond(HttpStatusCode.NotFound)))
        }
        // Any role may delete (it works with patients) and undo; only patients of this clinic, not shared ones.
        delete("/{document}") {
            val clinic = call.clinic
            val document = call.parameters["document"].orEmpty()
            call.respond(clinic.shown(service.delete(clinic.id, document, call.owner) ?: return@delete call.respond(HttpStatusCode.NotFound)))
        }
        // R-08: anyone who sees the patient may see the name a list hides, but it is logged (R-22).
        post("/{document}/reveal-name") {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val revealed = service.revealName(visible, call.parameters["document"].orEmpty(), call.owner)
            call.respond(clinic.shown(revealed ?: return@post call.respond(HttpStatusCode.NotFound)))
        }
        // R-32: only the administrator, who answers for the clinic as data controller: whether the request applies
        // (LOPDP art. 18) is the clinic's call, and it can't be undone. Only patients of this clinic, not shared ones.
        post("/{document}/erase-contact") {
            val clinic = call.clinic
            if (!clinic.isAdmin) return@post call.respond(HttpStatusCode.Forbidden)
            val erased = service.eraseContact(clinic.id, call.parameters["document"].orEmpty(), call.owner)
            call.respond(clinic.shown(erased ?: return@post call.respond(HttpStatusCode.NotFound)))
        }
        // R-12: any role may see what changed and who changed it; the clinical versions only the health chain (R-21).
        get("/{document}/versions") {
            val clinic = call.clinic
            val visible = call.visibleClinics
            val versions = service.versions(visible, call.parameters["document"].orEmpty(), call.owner)
                ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respond(versions.filter { clinic.seesClinical || !it.clinical }.map { it.copy(data = clinic.shown(it.data)) })
        }
        post("/{document}/restore") {
            val clinic = call.clinic
            val document = call.parameters["document"].orEmpty()
            call.respond(clinic.shown(service.restore(clinic.id, document, call.owner) ?: return@post call.respond(HttpStatusCode.NotFound)))
        }
    }
}
