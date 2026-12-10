package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.visibleClinics
import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.ConsultationDiagnoses
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.Prescriptions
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
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.ageText
import com.luminesway.infinityclinic.patients.documentLabel
import com.luminesway.infinityclinic.patients.establishment
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.respondPdf
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import kotlin.time.Duration.Companion.days

/**
 * Prescriptions (R-43) of the patients a clinic sees. R-12: only reads and inserts; voiding and reissuing are new rows.
 * Each belongs to its patient's clinic, which may be another sharing clinic of the owner.
 */
class PrescriptionService(private val db: Database) {
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Created(val prescription: Prescription) : Outcome
        /** A08: [Prescription.uid] was already stored for this patient by the same author: that record, unchanged. */
        data class Existing(val prescription: Prescription) : Outcome
        /** A08: [Prescription.uid] is another patient's or another author's record. */
        data object UidTaken : Outcome
        data object NoPatient : Outcome
        /** [Prescription.consultationId] is not a consultation of this patient. */
        data object NoConsultation : Outcome
        /** ACESS‑2022‑0046: a controlled prescription needs the consultation's CIE‑10 diagnosis. */
        data object NoDiagnosis : Outcome
        /** [Prescription.replacesId] is not an issued prescription of this patient. */
        data object NoOriginal : Outcome
        /** The original was already voided or reissued. */
        data object AlreadyReplaced : Outcome
        /** R-43: [Prescription.replacesId] is someone else's and the account isn't the clinic's administrator. */
        data object NotAllowed : Outcome
        /** R-42 (F3): the prescriber's profile lacks something [gaps] asks for. */
        data object ProfileIncomplete : Outcome
    }

    /**
     * Every prescription of a live patient among [clinicIds], voided ones included. Logs a READ (R-22). Null: no patient.
     * With [syncPull] (the desktop sync, [com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER]) it logs [logSyncPull] instead (A02).
     */
    fun list(clinicIds: List<Long>, document: String, by: String, syncPull: Boolean = false): List<Prescription>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        logRead(by, clinicId, document, syncPull)
        toPrescriptions(rowsOf(clinicId, document))
    }

    /** R-02/R-43: the stored document type of a live patient among [clinicIds]; null if none, or from before R-02. */
    fun documentType(clinicIds: List<Long>, document: String): DocumentType? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        Patients.selectAll().where { Patients.uid eq key.uid }.single()[Patients.documentType]?.let(DocumentType::valueOf)
    }

    /**
     * Stores [p] (validated and cleaned) for a live patient among [clinicIds], issued by [by] now (R-11), and logs a
     * CREATE (R-22). An ANULADA record keeps no items and hangs from the original's consultation. [syncedAt]: the
     * original time of [by]'s own prescription brought by a desktop sync ([syncedCreatedAt]), kept with its
     * [Prescription.issuer] copy instead of now and the profile now. R-43: voiding or reissuing is for the original's
     * author or, with [isClinicAdmin], the clinic's administrator ([mayBeReplacedBy]).
     */
    fun create(
        clinicIds: List<Long>, document: String, p: Prescription, by: String, syncedAt: Long? = null, isClinicAdmin: Boolean = false,
    ): Outcome = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        when (val m = uidMatch(p.uid, Prescriptions.uid, Prescriptions.id, Prescriptions.clinicId, Prescriptions.document, Prescriptions.authorEmail, clinicId, key.documents, by)) {
            // A08: sent again (a retry, a double click, a second sync): the stored one, with no new log line (R-22).
            is UidMatch.Same -> return@transaction Outcome.Existing(toPrescriptions(rowsOf(clinicId, document)).single { it.id == m.id })
            UidMatch.Taken -> return@transaction Outcome.UidTaken
            UidMatch.None -> {}
        }
        val original = p.replacesId?.let { id ->
            val row = rowsOf(clinicId, document).singleOrNull { it[Prescriptions.id] == id }
            if (row == null || row[Prescriptions.status] != PrescriptionStatus.EMITIDA.name) return@transaction Outcome.NoOriginal
            if (!Prescriptions.selectAll().where { Prescriptions.replacesId eq id }.empty()) return@transaction Outcome.AlreadyReplaced
            if (!Prescription(0, authorEmail = row[Prescriptions.authorEmail]).mayBeReplacedBy(by, isClinicAdmin)) return@transaction Outcome.NotAllowed
            row
        }
        val voiding = p.status == PrescriptionStatus.ANULADA
        val consultationId = if (voiding) original!![Prescriptions.consultationId] else p.consultationId
        Consultations.selectAll()
            .where { (Consultations.id eq consultationId) and (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document)) }
            .singleOrNull() ?: return@transaction Outcome.NoConsultation
        if (p.controlled && !voiding &&
            ConsultationDiagnoses.selectAll().where { ConsultationDiagnoses.consultationId eq consultationId }.empty()
        ) return@transaction Outcome.NoDiagnosis
        val issued = syncedAt ?: System.currentTimeMillis()
        val issuer = p.issuer.orProfileOf(by, syncedAt != null)
        // R-42 (F3): issuing needs a complete profile. Voiding issues nothing, and a sync copy keeps the issuer it had.
        if (!voiding && syncedAt == null && issuer.gaps().isNotEmpty()) return@transaction Outcome.ProfileIncomplete
        val stored = p.copy(
            consultationId = consultationId, items = if (voiding) emptyList() else p.items, controlled = p.controlled && !voiding,
            warningSigns = p.warningSigns.takeUnless { voiding }, recommendations = p.recommendations.takeUnless { voiding },
            clinicId = clinicId, document = document, authorEmail = by, issuedAt = issued, replacedById = null, issuer = issuer,
            uid = p.uid ?: newUid(),
        )
        val id = Prescriptions.insert {
            it[Prescriptions.uid] = stored.uid!!
            it[Prescriptions.clinicId] = clinicId
            it[Prescriptions.document] = document
            it[Prescriptions.consultationId] = consultationId
            it[authorEmail] = by
            it[issuedAt] = issued
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
            it[status] = stored.status.name
            it[controlled] = stored.controlled
            it[items] = Json.encodeToString(stored.items)
            it[warningSigns] = stored.warningSigns
            it[recommendations] = stored.recommendations
            it[replacesId] = stored.replacesId
            Prescriptions.issuer.write(it, issuer)
        }[Prescriptions.id]
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(stored.copy(id = id))
    }

    /**
     * The PDF of the issued prescription [id] (R-43) through the T17 generator (R-40), with the prescriber's details
     * (R-42), logged as a PRINT by [by] in the same transaction (R-22). Null, and nothing logged, if there is no such
     * EMITIDA prescription of a live patient among [clinicIds]. A voided or reissued one prints marked as not valid.
     *
     * F3 (AM 0031‑2020 art. 6 ⚠️): city (the patient's branch), age in years and months under 5 ([ageText]), allergies
     * or "no registradas", the CIE‑10 diagnosis on every prescription, quantities in numbers and words, the
     * antimicrobial validity, and a tear-off part ([com.luminesway.infinityclinic.pdf.PdfWriter.cutLine]) with the
     * indications for the patient.
     */
    fun pdf(clinicIds: List<Long>, document: String, id: Long, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val document = key.document
        val row = patients.patientRows.selectAll().where { Patients.uid eq key.uid }.single()
        val patient = patients.toPatient(row)
        val rows = rowsOf(patient.clinicId, document)
        val all = toPrescriptions(rows)
        val p = all.singleOrNull { it.id == id && it.status == PrescriptionStatus.EMITIDA } ?: return@transaction null
        val clinic = Clinics.selectAll().where { Clinics.id eq patient.clinicId }.single()
        val issuer = rows.single { it[Prescriptions.id] == id }.issuer(Prescriptions.issuer, p.authorEmail)
        logAccess(by, patient.clinicId, document, AccessAction.PRINT, now)
        confidentialPdf("Receta", now, branchZone(row)) {
            title(if (p.controlled) "Receta (psicotrópico o estupefaciente)" else "Receta")
            text("Receta n.º ${p.id} · emitida el ${date(p.issuedAt)}")
            // R-43 (AM 0031‑2020 art. 6 ⚠️): city and date (dd/mm/aaaa) of the prescription.
            field("Ciudad", row.getOrNull(Branches.city)?.ifBlank { null } ?: "—")
            field("Fecha", date(p.issuedAt, time = false))
            p.replacedById?.let { newer -> all.single { it.id == newer } }?.let {
                text(
                    if (it.status == PrescriptionStatus.ANULADA) "ANULADA el ${date(it.issuedAt)}: no es válida."
                    else "REEMPLAZADA el ${date(it.issuedAt)} por la receta n.º ${it.id}: no es válida.",
                )
            }
            p.replacesId?.let { text("Reemplaza a la receta n.º $it.") }
            establishment(clinic, row)
            heading("Paciente")
            field("Nombre", patient.displayLabel) // R-08: the document for a catastrophic disease
            field(patient.documentType?.let(::documentLabel) ?: "Documento", patient.document)
            field("Historia clínica n.º", patient.document) // R-03: the document is the record number
            // R-43: the age when prescribed, in years and months under 5 (AM 0031‑2020 art. 6 ⚠️).
            field("Edad", ageText(patient.birthDate, Instant.ofEpochMilli(p.issuedAt).atZone(zone).toLocalDate().toKotlinLocalDate()))
            // Never left out: the agreement asks for them. H17: «none known» was asked; «no registradas» never was.
            field("Alergias", patient.allergies ?: if (patient.noKnownAllergies) "Sin alergias conocidas" else "no registradas")
            // R-43: the CIE‑10 diagnosis on every prescription (AM 0031‑2020 art. 6 ⚠️; ACESS‑2022‑0046 for controlled ones).
            ConsultationDiagnoses.selectAll().where { ConsultationDiagnoses.consultationId eq p.consultationId }
                .orderBy(ConsultationDiagnoses.position)
                .forEach { field("Diagnóstico", "${it[ConsultationDiagnoses.code]} ${it[ConsultationDiagnoses.description]}") }
            // ACESS‑2022‑0046: not the official ACESS form (its number and QR).
            if (p.controlled) text("Registro de la prescripción. No sustituye al formato oficial de receta especial de ACESS.")
            heading("Prescripción")
            p.items.forEachIndexed { i, item ->
                // LOS art. 7 g: the generic name first, the brand after it.
                subheading("${i + 1}. ${item.label()}")
                field("Forma farmacéutica", item.form)
                field("Cantidad", item.quantityText()) // in numbers and words; free text on a record from before F3
                field("Indicaciones", item.posology())
                if (item.antimicrobial) {
                    val until = date(p.issuedAt + ANTIMICROBIAL_VALID_DAYS.days.inWholeMilliseconds, time = false)
                    field("Antimicrobiano", "válida por $ANTIMICROBIAL_VALID_DAYS días, hasta el $until")
                }
            }
            // R-42: who prescribes, as their profile said when issuing (R-11).
            issuerSection(issuer, p.authorEmail)
            // R-43: the tear-off indications for the patient, DCI first, with who to call.
            cutLine()
            heading("Indicaciones para el paciente")
            p.items.forEachIndexed { i, item ->
                subheading("${i + 1}. ${item.label()}")
                text(item.posology())
            }
            field("Signos de alarma", p.warningSigns)
            field("Recomendaciones", p.recommendations)
            field("Profesional", issuer.name ?: p.authorEmail)
            field("Registro ACESS", issuer.acessRegistration)
            field("Teléfono", issuer.phone)
        }
    }

    private fun rowsOf(clinicId: Long, document: String) = Prescriptions.selectAll()
        .where { (Prescriptions.clinicId eq clinicId) and (Prescriptions.document inList documentsOf(clinicId, document)) }
        .orderBy(Prescriptions.id).toList()
}

/** LOS art. 7 g: "Amoxicilina (Amoxil) 500 mg", the generic name first, the brand after it. */
private fun PrescriptionItem.label() = "$genericName${brandName?.let { " ($it)" }.orEmpty()} $concentration"

/** "1 cápsula, cada 8 horas, vía oral, durante 7 días". */
private fun PrescriptionItem.posology() = "$dose, $frequency, vía $route, durante $durationDays ${if (durationDays == 1) "día" else "días"}"

/**
 * [rows] of [Prescriptions] with their author's name, each knowing which row voids or replaces it (every version must
 * be among [rows]). Runs in the caller's transaction; also used by the exports (R-33, R-41).
 */
internal fun toPrescriptions(rows: List<ResultRow>): List<Prescription> {
    // R-12: "replaced" is derived from the newer row pointing back, so the original is never touched.
    val replacedBy = rows.mapNotNull { r -> r[Prescriptions.replacesId]?.let { it to r[Prescriptions.id] } }.toMap()
    val names = Users.selectAll().where { Users.email inList rows.map { it[Prescriptions.authorEmail] }.distinct() }
        .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
    return rows.map {
        Prescription(
            consultationId = it[Prescriptions.consultationId],
            items = Json.decodeFromString(it[Prescriptions.items]),
            controlled = it[Prescriptions.controlled],
            status = PrescriptionStatus.valueOf(it[Prescriptions.status]),
            replacesId = it[Prescriptions.replacesId],
            warningSigns = it[Prescriptions.warningSigns],
            recommendations = it[Prescriptions.recommendations],
            id = it[Prescriptions.id],
            clinicId = it[Prescriptions.clinicId],
            document = it[Prescriptions.document],
            authorEmail = it[Prescriptions.authorEmail],
            authorName = it[Prescriptions.issuer.name] ?: names[it[Prescriptions.authorEmail]],
            issuedAt = it[Prescriptions.issuedAt],
            replacedById = replacedBy[it[Prescriptions.id]],
            issuer = it.issuer(Prescriptions.issuer, it[Prescriptions.authorEmail]),
            uid = it[Prescriptions.uid],
        )
    }
}

/**
 * `GET|POST /clinics/{id}/patients/{document}/prescriptions` and `GET …/prescriptions/{pid}/pdf` (R-43). R-12: no
 * update or delete. R-21: reading and printing need clinical access; issuing or reissuing needs a prescribing staff type
 * (LOS art. 168, [prescribes]), else 403. Mounted inside [clinical]. R-43: voiding or reissuing is for the original's author or the clinic's
 * administrator (who still needs clinical access to void), others get 403; a controlled prescription for a patient
 * stored as [DocumentType.SIN_DOCUMENTO] (R-02; by type, not by the number) is a 400 CONTROLLED_NO_DOCUMENT. A clinic the account isn't in, or a patient it doesn't see, 404.
 * R-46: nothing here sends the prescription to the patient. R-42 (F3): issuing or reissuing with a profile that has
 * [gaps] is a 400 [PROFILE_INCOMPLETE]; voiding and sync copies aren't checked.
 */
fun Route.prescriptionRoutes(service: PrescriptionService) {
    route("/prescriptions") {
        get {
            val list = service.list(call.visibleClinics, call.parameters["document"].orEmpty(), call.owner, call.syncPull)
                ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respond(list)
        }
        post {
            val clinic = call.clinic
            val sent = call.receive<Prescription>().cleaned()
            requireValidUids(sent.uid)
            val voiding = sent.status == PrescriptionStatus.ANULADA
            if (!voiding && !clinic.myStaffType.prescribes) return@post call.respond(HttpStatusCode.Forbidden)
            val syncedAt = call.syncedCreatedAt(sent.authorEmail)
            val document = call.parameters["document"].orEmpty()
            // R-43 (F3): a sync copy issued before F3 keeps its free-text quantity.
            val errors = sent.validate(service.documentType(call.visibleClinics, document), allowLegacy = syncedAt != null)
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            when (val outcome = retryingUidRace { service.create(call.visibleClinics, document, sent, call.owner, syncedAt, clinic.isAdmin) }) {
                is PrescriptionService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.prescription)
                is PrescriptionService.Outcome.Existing -> call.respond(outcome.prescription)
                PrescriptionService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                PrescriptionService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                PrescriptionService.Outcome.NoConsultation -> call.respond(HttpStatusCode.BadRequest, listOf("CONSULTATION_NOT_FOUND"))
                PrescriptionService.Outcome.NoDiagnosis -> call.respond(HttpStatusCode.BadRequest, listOf("DIAGNOSIS_REQUIRED"))
                PrescriptionService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                PrescriptionService.Outcome.AlreadyReplaced -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_REPLACED"))
                PrescriptionService.Outcome.NotAllowed -> call.respond(HttpStatusCode.Forbidden)
                PrescriptionService.Outcome.ProfileIncomplete -> call.respond(HttpStatusCode.BadRequest, listOf(PROFILE_INCOMPLETE))
            }
        }
        get("/{pid}/pdf") {
            val id = call.parameters["pid"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
            val pdf = service.pdf(call.visibleClinics, call.parameters["document"].orEmpty(), id, call.owner)
                ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respondPdf(pdf, "receta")
        }
    }
}
