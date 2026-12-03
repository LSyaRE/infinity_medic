package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.ConsultationDiagnoses
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.Prescriptions
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.establishment
import com.luminesway.infinityclinic.patients.professionLabel
import com.luminesway.infinityclinic.patients.seesClinical
import com.luminesway.infinityclinic.pdf.PDF_ZONE
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.pdfDate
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

/**
 * Prescriptions (R-43) of the patients a clinic sees. R-12: only reads and inserts; voiding and reissuing are new rows.
 * Each belongs to its patient's clinic, which may be another sharing clinic of the owner.
 */
class PrescriptionService(private val db: Database) {
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Created(val prescription: Prescription) : Outcome
        data object NoPatient : Outcome
        /** [Prescription.consultationId] is not a consultation of this patient. */
        data object NoConsultation : Outcome
        /** ACESS‑2022‑0046: a controlled prescription needs the consultation's CIE‑10 diagnosis. */
        data object NoDiagnosis : Outcome
        /** [Prescription.replacesId] is not an issued prescription of this patient. */
        data object NoOriginal : Outcome
        /** The original was already voided or reissued. */
        data object AlreadyReplaced : Outcome
    }

    /** Every prescription of a live patient among [clinicIds], voided ones included. Logs a READ (R-22). Null: no patient. */
    fun list(clinicIds: List<Long>, document: String, by: String): List<Prescription>? = transaction(db) {
        val clinicId = patientClinic(clinicIds, document) ?: return@transaction null
        logAccess(by, clinicId, document, AccessAction.READ)
        toPrescriptions(rowsOf(clinicId, document))
    }

    /**
     * Stores [p] (validated and cleaned) for a live patient among [clinicIds], issued by [by] now (R-11), and logs a
     * CREATE (R-22). An ANULADA record keeps no items and hangs from the original's consultation.
     */
    fun create(clinicIds: List<Long>, document: String, p: Prescription, by: String): Outcome = transaction(db) {
        val clinicId = patientClinic(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val original = p.replacesId?.let { id ->
            val row = rowsOf(clinicId, document).singleOrNull { it[Prescriptions.id] == id }
            if (row == null || row[Prescriptions.status] != PrescriptionStatus.EMITIDA.name) return@transaction Outcome.NoOriginal
            if (!Prescriptions.selectAll().where { Prescriptions.replacesId eq id }.empty()) return@transaction Outcome.AlreadyReplaced
            row
        }
        val voiding = p.status == PrescriptionStatus.ANULADA
        val consultationId = if (voiding) original!![Prescriptions.consultationId] else p.consultationId
        Consultations.selectAll()
            .where { (Consultations.id eq consultationId) and (Consultations.clinicId eq clinicId) and (Consultations.document eq document) }
            .singleOrNull() ?: return@transaction Outcome.NoConsultation
        if (p.controlled && !voiding &&
            ConsultationDiagnoses.selectAll().where { ConsultationDiagnoses.consultationId eq consultationId }.empty()
        ) return@transaction Outcome.NoDiagnosis
        val now = System.currentTimeMillis()
        val stored = p.copy(
            consultationId = consultationId, items = if (voiding) emptyList() else p.items, controlled = p.controlled && !voiding,
            clinicId = clinicId, document = document, authorEmail = by, issuedAt = now, replacedById = null,
        )
        val id = Prescriptions.insert {
            it[Prescriptions.clinicId] = clinicId
            it[Prescriptions.document] = document
            it[Prescriptions.consultationId] = consultationId
            it[authorEmail] = by
            it[issuedAt] = now
            it[status] = stored.status.name
            it[controlled] = stored.controlled
            it[items] = Json.encodeToString(stored.items)
            it[replacesId] = stored.replacesId
        }[Prescriptions.id]
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(stored.copy(id = id))
    }

    /**
     * The PDF of the issued prescription [id] (R-43) through the T17 generator (R-40), with the prescriber's details
     * (R-42), logged as a PRINT by [by] in the same transaction (R-22). Null, and nothing logged, if there is no such
     * EMITIDA prescription of a live patient among [clinicIds]. A voided or reissued one prints marked as not valid.
     */
    fun pdf(clinicIds: List<Long>, document: String, id: Long, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        val row = patients.patientRows.selectAll()
            .where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) and Patients.deletedAt.isNull() }
            .firstOrNull() ?: return@transaction null
        val patient = patients.toPatient(row)
        val all = toPrescriptions(rowsOf(patient.clinicId, document))
        val p = all.singleOrNull { it.id == id && it.status == PrescriptionStatus.EMITIDA } ?: return@transaction null
        val clinic = Clinics.selectAll().where { Clinics.id eq patient.clinicId }.single()
        val author = Users.selectAll().where { Users.email eq p.authorEmail }.singleOrNull()
        logAccess(by, patient.clinicId, document, AccessAction.PRINT, now)
        confidentialPdf("Receta", now) {
            title(if (p.controlled) "Receta (psicotrópico o estupefaciente)" else "Receta")
            text("Receta n.º ${p.id} · emitida el ${pdfDate(p.issuedAt)}")
            p.replacedById?.let { newer -> all.single { it.id == newer } }?.let {
                text(
                    if (it.status == PrescriptionStatus.ANULADA) "ANULADA el ${pdfDate(it.issuedAt)}: no es válida."
                    else "REEMPLAZADA el ${pdfDate(it.issuedAt)} por la receta n.º ${it.id}: no es válida.",
                )
            }
            p.replacesId?.let { text("Reemplaza a la receta n.º $it.") }
            establishment(clinic, row)
            heading("Paciente")
            field("Nombre", listOfNotNull(patient.firstSurname, patient.secondSurname, patient.firstName, patient.middleName).joinToString(" "))
            field(if (patient.documentType == DocumentType.CEDULA) "Cédula" else "Documento", patient.document)
            field("Historia clínica n.º", patient.document) // R-03: the document is the record number
            val today = Instant.ofEpochMilli(now).atZone(PDF_ZONE).toLocalDate().toKotlinLocalDate()
            field("Edad", "${patient.ageOn(today)} años")
            if (p.controlled) {
                // ACESS‑2022‑0046: recorded with the CIE‑10 diagnosis. Not the official ACESS form (its number and QR).
                ConsultationDiagnoses.selectAll().where { ConsultationDiagnoses.consultationId eq p.consultationId }
                    .orderBy(ConsultationDiagnoses.position)
                    .forEach { field("Diagnóstico", "${it[ConsultationDiagnoses.code]} ${it[ConsultationDiagnoses.description]}") }
                text("Registro de la prescripción. No sustituye al formato oficial de receta especial de ACESS.")
            }
            heading("Prescripción")
            p.items.forEachIndexed { i, item ->
                // LOS art. 7 g: the generic name first, the brand after it.
                subheading("${i + 1}. ${item.genericName}${item.brandName?.let { " ($it)" }.orEmpty()} ${item.concentration}")
                field("Forma farmacéutica", item.form)
                field("Cantidad", item.quantity)
                field("Indicaciones", "${item.dose}, ${item.frequency}, vía ${item.route}, durante ${item.durationDays} días")
            }
            // R-42: who prescribes, as their profile says.
            heading("Profesional")
            field("Nombre", p.authorName ?: p.authorEmail)
            field("Profesión", author?.get(Users.profession)?.let { professionLabel(Profession.valueOf(it)) })
            field("Especialidad", author?.get(Users.specialty))
            field("Cédula", author?.get(Users.cedula))
            field("Registro ACESS", author?.get(Users.acessRegistration))
            field("Teléfono", author?.get(Users.phone))
        }
    }

    private fun rowsOf(clinicId: Long, document: String) = Prescriptions.selectAll()
        .where { (Prescriptions.clinicId eq clinicId) and (Prescriptions.document eq document) }
        .orderBy(Prescriptions.id).toList()

    private fun patientClinic(clinicIds: List<Long>, document: String): Long? =
        Patients.selectAll()
            .where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) and Patients.deletedAt.isNull() }
            .firstOrNull()?.get(Patients.clinicId)
}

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
            id = it[Prescriptions.id],
            clinicId = it[Prescriptions.clinicId],
            document = it[Prescriptions.document],
            authorEmail = it[Prescriptions.authorEmail],
            authorName = names[it[Prescriptions.authorEmail]],
            issuedAt = it[Prescriptions.issuedAt],
            replacedById = replacedBy[it[Prescriptions.id]],
        )
    }
}

/**
 * `GET|POST /clinics/{id}/patients/{document}/prescriptions` and `GET …/prescriptions/{pid}/pdf` (R-43). R-12: no
 * update or delete. R-21: reading and printing need clinical access; issuing or voiding needs a prescribing staff type
 * (LOS art. 168, [prescribes]), else 403. A clinic the account isn't in, or a patient it doesn't see, 404.
 * R-46: nothing here sends the prescription to the patient.
 */
fun Route.prescriptionRoutes(service: PrescriptionService, clinics: ClinicService) {
    authenticate(AUTH_BEARER) {
        route("/clinics/{id}/patients/{document}/prescriptions") {
            val clinicOf = { call: ApplicationCall ->
                call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
            }
            get {
                val clinic = clinicOf(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                val list = service.list(clinics.visibleIds(clinic), call.parameters["document"].orEmpty(), call.owner)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(list)
            }
            post {
                val clinic = clinicOf(call) ?: return@post call.respond(HttpStatusCode.NotFound)
                if (!clinic.myStaffType.prescribes) return@post call.respond(HttpStatusCode.Forbidden)
                val sent = call.receive<Prescription>().cleaned()
                val errors = sent.validate()
                if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
                when (val outcome = service.create(clinics.visibleIds(clinic), call.parameters["document"].orEmpty(), sent, call.owner)) {
                    is PrescriptionService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.prescription)
                    PrescriptionService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                    PrescriptionService.Outcome.NoConsultation -> call.respond(HttpStatusCode.BadRequest, listOf("CONSULTATION_NOT_FOUND"))
                    PrescriptionService.Outcome.NoDiagnosis -> call.respond(HttpStatusCode.BadRequest, listOf("DIAGNOSIS_REQUIRED"))
                    PrescriptionService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                    PrescriptionService.Outcome.AlreadyReplaced -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_REPLACED"))
                }
            }
            get("/{pid}/pdf") {
                val clinic = clinicOf(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                val id = call.parameters["pid"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val pdf = service.pdf(clinics.visibleIds(clinic), call.parameters["document"].orEmpty(), id, call.owner)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respondPdf(pdf, "receta")
            }
        }
    }
}
