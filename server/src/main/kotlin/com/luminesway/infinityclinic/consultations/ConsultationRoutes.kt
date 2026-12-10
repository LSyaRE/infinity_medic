package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ConsultationDiagnoses
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.patients.documentsOf
import com.luminesway.infinityclinic.patients.patientKey
import com.luminesway.infinityclinic.UidMatch
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.requireValidUids
import com.luminesway.infinityclinic.retryingUidRace
import com.luminesway.infinityclinic.uidMatch
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.logRead
import com.luminesway.infinityclinic.audit.logSyncPull
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.patients.seesClinical
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * Consultations (R-10) of the patients a clinic sees. R-12: only reads and inserts; there is deliberately no update
 * or delete. Each consultation belongs to its patient's clinic, which may be another sharing clinic of the owner.
 */
class ConsultationService(private val db: Database) {

    sealed interface Outcome {
        data class Created(val consultation: Consultation) : Outcome
        /** A08: [Consultation.uid] was already stored for this patient by the same author: that record, unchanged. */
        data class Existing(val consultation: Consultation) : Outcome
        /** A08: [Consultation.uid] is another patient's or another author's record. */
        data object UidTaken : Outcome
        data object NoPatient : Outcome
        /** [Consultation.replacesId] is not a consultation of this patient. */
        data object NoOriginal : Outcome
        /** The original was already corrected: correct the newest version instead. */
        data object AlreadyReplaced : Outcome
    }

    /**
     * Every consultation of a live patient among [clinicIds], corrected ones included, in the order the patient was
     * seen ([Consultation.attendedAt], R-26). Logs a READ by [by] (R-22). Null if there is no such patient.
     * With [syncPull] (the desktop sync, [com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER]) it logs [logSyncPull] instead (A02).
     */
    fun list(clinicIds: List<Long>, document: String, by: String, syncPull: Boolean = false): List<Consultation>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        val rows = rowsOf(clinicId, document)
        logRead(by, clinicId, document, syncPull)
        toConsultations(rows)
    }

    /**
     * Stores [c] (validated and cleaned) for a live patient among [clinicIds], written by [by] now (R-11), and logs a
     * CREATE (R-22). [attendedAt][Consultation.attendedAt] defaults to the corrected version's, or to that moment; a
     * correction sent without it is the same visit, so it also keeps the original's paper mark (R-26). [syncedAt]: the original time of
     * [by]'s own record brought by a desktop sync ([syncedCreatedAt]), kept instead of now.
     */
    fun create(clinicIds: List<Long>, document: String, c: Consultation, branchId: Long?, by: String, syncedAt: Long? = null): Outcome = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        when (val m = uidMatch(c.uid, Consultations.uid, Consultations.id, Consultations.clinicId, Consultations.document, Consultations.authorEmail, clinicId, key.documents, by)) {
            // A08: sent again (a retry, a double click, a second sync): the stored one, with no new log line (R-22).
            is UidMatch.Same -> return@transaction Outcome.Existing(toConsultations(rowsOf(clinicId, document)).single { it.id == m.id })
            UidMatch.Taken -> return@transaction Outcome.UidTaken
            UidMatch.None -> {}
        }
        val original = c.replacesId?.let { originalId ->
            val row = Consultations.selectAll()
                .where { (Consultations.id eq originalId) and (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document)) }
                .singleOrNull() ?: return@transaction Outcome.NoOriginal
            if (!Consultations.selectAll().where { Consultations.replacesId eq originalId }.empty()) {
                return@transaction Outcome.AlreadyReplaced
            }
            row
        }
        val created = syncedAt ?: System.currentTimeMillis()
        val uid = c.uid ?: newUid()
        // R-11: a correction left without a visit time keeps the original's; only the record changes.
        val attended = c.attendedAt ?: original?.get(Consultations.attendedAt) ?: created
        val transcribed = c.transcribedFromPaper || (c.attendedAt == null && original?.get(Consultations.transcribedFromPaper) == true)
        // R-11 (C26): only a sent day can lack its time; the server's clock always has one.
        val dayOnly = if (c.attendedAt != null) c.attendedDayOnly else original?.get(Consultations.attendedDayOnly) == true
        val stored = c.copy(transcribedFromPaper = transcribed, attendedDayOnly = dayOnly, clinicId = clinicId, document = document, branchId = branchId, authorEmail = by, createdAt = created, attendedAt = attended, uid = uid)
        val id = Consultations.insert {
            it[Consultations.uid] = uid
            it[Consultations.clinicId] = clinicId
            it[Consultations.document] = document
            it[Consultations.branchId] = branchId
            it[authorEmail] = by
            it[createdAt] = created
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
            it[attendedAt] = attended
            it[transcribedFromPaper] = transcribed
            it[attendedDayOnly] = dayOnly
            it[reason] = c.reason
            it[history] = c.history
            it[currentIllness] = c.currentIllness
            it[vitals] = Json.encodeToString(c.vitals)
            it[exam] = c.exam
            it[plan] = c.plan
            it[replacesId] = c.replacesId
        }[Consultations.id]
        c.diagnoses.forEachIndexed { i, d ->
            ConsultationDiagnoses.insert {
                it[consultationId] = id
                it[position] = i
                it[code] = d.code
                it[description] = d.description
                it[system] = d.system
                it[version] = d.version
                it[kind] = d.kind.name
            }
        }
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(stored.copy(id = id))
    }

    /** Patient [document]'s consultations in [clinicId], in the order they were seen (R-26). */
    private fun rowsOf(clinicId: Long, document: String) = Consultations.selectAll()
        .where { (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document)) }
        .orderBy(Consultations.attendedAt to SortOrder.ASC, Consultations.id to SortOrder.ASC).toList()
}

/** The clinic among [clinicIds] holding live patient [document] (A16: current or earlier), or null. Caller's transaction. */
internal fun patientClinic(clinicIds: List<Long>, document: String): Long? = patientKey(clinicIds, document)?.clinicId

/**
 * [rows] of [Consultations] with their diagnoses and author's name, in the same order, each knowing which row corrects it. Every version
 * of a corrected consultation must be among [rows] for [Consultation.replacedById] to be filled. Runs in the caller's
 * transaction; also used by the clinic export (R-33).
 */
internal fun toConsultations(rows: List<ResultRow>): List<Consultation> {
    val diagnoses = ConsultationDiagnoses.selectAll()
        .where { ConsultationDiagnoses.consultationId inList rows.map { it[Consultations.id] } }
        .orderBy(ConsultationDiagnoses.position)
        .groupBy({ it[ConsultationDiagnoses.consultationId] }) {
            Diagnosis(
                it[ConsultationDiagnoses.code], it[ConsultationDiagnoses.description],
                DiagnosisKind.valueOf(it[ConsultationDiagnoses.kind]),
                it[ConsultationDiagnoses.system], it[ConsultationDiagnoses.version],
            )
        }
    // R-12: "replaced" is derived from the correction pointing back, so the original row is never touched.
    val replacedBy = rows.mapNotNull { r -> r[Consultations.replacesId]?.let { it to r[Consultations.id] } }.toMap()
    val names = Users.selectAll().where { Users.email inList rows.map { it[Consultations.authorEmail] }.distinct() }
        .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
    return rows.map {
        toConsultation(it, diagnoses[it[Consultations.id]].orEmpty(), replacedBy[it[Consultations.id]])
            .copy(authorName = names[it[Consultations.authorEmail]])
    }
}

private fun toConsultation(r: ResultRow, diagnoses: List<Diagnosis>, replacedById: Long?) = Consultation(
    reason = r[Consultations.reason],
    history = r[Consultations.history],
    currentIllness = r[Consultations.currentIllness],
    vitals = Json.decodeFromString(r[Consultations.vitals]),
    exam = r[Consultations.exam],
    diagnoses = diagnoses,
    plan = r[Consultations.plan],
    replacesId = r[Consultations.replacesId],
    attendedAt = r[Consultations.attendedAt],
    transcribedFromPaper = r[Consultations.transcribedFromPaper],
    attendedDayOnly = r[Consultations.attendedDayOnly],
    id =r[Consultations.id],
    clinicId = r[Consultations.clinicId],
    document = r[Consultations.document],
    branchId = r[Consultations.branchId],
    authorEmail = r[Consultations.authorEmail],
    createdAt = r[Consultations.createdAt],
    replacedById = replacedById,
    uid = r[Consultations.uid],
)

/**
 * Mounted under /clinics/{id}, inside the authenticated routes; [scope] works as for the patient routes.
 * R-12: GET and POST only. A correction is a POST with [Consultation.replacesId].
 * R-21: consultations are clinical data, so staff who don't see it get 403 on both.
 */
fun Route.consultationRoutes(service: ConsultationService, scope: (ApplicationCall) -> Pair<Clinic, List<Long>>?) {
    route("/patients/{document}/consultations") {
        get {
            val (clinic, visible) = scope(call) ?: return@get call.respond(HttpStatusCode.NotFound)
            if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
            val document = call.parameters["document"].orEmpty()
            call.respond(service.list(visible, document, call.owner, call.syncPull) ?: return@get call.respond(HttpStatusCode.NotFound))
        }
        post {
            val (clinic, visible) = scope(call) ?: return@post call.respond(HttpStatusCode.NotFound)
            if (!clinic.seesClinical) return@post call.respond(HttpStatusCode.Forbidden)
            val document = call.parameters["document"].orEmpty()
            val sent = call.receive<Consultation>().cleaned()
            requireValidUids(sent.uid)
            val syncedAt = call.syncedCreatedAt(sent.authorEmail)
            val errors = sent.validate(System.currentTimeMillis())
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            // Heads and workers attend in their own branch; the administrator may say which.
            val branchId = clinic.myBranchId ?: sent.branchId?.takeIf { id -> clinic.branches.any { it.id == id } }
            when (val outcome = retryingUidRace { service.create(visible, document, sent, branchId, call.owner, syncedAt) }) {
                is ConsultationService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.consultation)
                is ConsultationService.Outcome.Existing -> call.respond(outcome.consultation)
                ConsultationService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                ConsultationService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                ConsultationService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                ConsultationService.Outcome.AlreadyReplaced -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_REPLACED"))
            }
        }
    }
}
