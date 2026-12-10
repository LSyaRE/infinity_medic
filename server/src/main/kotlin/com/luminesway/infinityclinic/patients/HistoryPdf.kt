package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.Vitals
import com.luminesway.infinityclinic.consultations.toConsultations
import com.luminesway.infinityclinic.pdf.PdfWriter
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.respondPdf
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.hours

/** A synced consultation that arrived later than this after its time says when it arrived (A05, R-11). */
private val SYNC_LATE = 24.hours

/**
 * R-40: one patient's clinical history as a [confidentialPdf]: the clinic and branch, the identification, the clinical
 * data (R-14) and every consultation in the order the patient was seen, corrected ones included and marked as
 * versions (R-12), each with its author's professional details (R-11, R-42).
 */
class HistoryPdfService(private val db: Database) {
    private val patients = PatientService(db)

    /**
     * The PDF of a live patient among [clinicIds], logged as a PRINT by [by] under the patient's own clinic in the
     * same transaction (R-22). Null, and nothing logged, if there is no such patient.
     */
    fun render(clinicIds: List<Long>, document: String, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        // A16: by its current or an earlier document; the consultations of every document it had.
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val row = patients.patientRows.selectAll().where { Patients.uid eq key.uid }.single()
        val patient = patients.toPatient(row)
        // The patient's own clinic: with shared patients it may not be the one asking.
        val clinic = Clinics.selectAll().where { Clinics.id eq patient.clinicId }.single()
        val rows = Consultations.selectAll()
            .where { (Consultations.clinicId eq patient.clinicId) and (Consultations.document inList key.documents) }
            .orderBy(Consultations.attendedAt to SortOrder.ASC, Consultations.id to SortOrder.ASC).toList()
        // Read from the row, not the core DTO: it isn't part of what apps receive (A05).
        val receivedAt = rows.associate { it[Consultations.id] to it[Consultations.receivedAt] }
        val consultations = toConsultations(rows)
        val authors = Users.selectAll().where { Users.email inList consultations.map { it.authorEmail }.distinct() }
            .associateBy { it[Users.email] }
        logAccess(by, patient.clinicId, patient.document, AccessAction.PRINT, now)
        confidentialPdf("Historia clínica", now, branchZone(row)) {
            title("Historia clínica")
            establishment(clinic, row)
            identification(patient, now)
            // A16 (R-02, R-40): paper records may carry an earlier number.
            field("Documentos anteriores", (key.documents - patient.document).joinToString(", ").ifEmpty { null })
            heading("Datos clínicos")
            if (!patient.hasClinical) text("Sin datos registrados.")
            field("Grupo sanguíneo", patient.bloodType)
            field("Alergias", patient.allergies)
            field("Antecedentes", patient.conditions)
            field("Medicación", patient.medications)
            heading("Consultas")
            if (consultations.isEmpty()) text("Sin consultas registradas.")
            consultations.forEach { consultation(it, authors[it.authorEmail], receivedAt[it.id]) }
        }
    }
}

/** The clinic's letterhead and the [branch]'s address (R-40, R-44): any row with [Branches] columns, or null. */
internal fun PdfWriter.establishment(clinic: ResultRow, branch: ResultRow?) {
    heading("Establecimiento")
    field("Clínica", clinic[Clinics.name])
    field("RUC", clinic[Clinics.taxId])
    field("Teléfono", clinic[Clinics.phone])
    field("Correo", clinic[Clinics.email])
    field("Sucursal", branch?.getOrNull(Branches.name))
    field("Dirección", listOfNotNull(branch?.getOrNull(Branches.address), branch?.getOrNull(Branches.city)).filter { it.isNotBlank() }.joinToString(", "))
    field("Teléfono de la sucursal", branch?.getOrNull(Branches.phone))
    field("Tipología", branch?.getOrNull(Branches.typology)?.let { Typology.valueOf(it).code })
    field("Unicódigo RUES", branch?.getOrNull(Branches.ruesCode))
}

private fun PdfWriter.identification(p: PatientSummary, now: Long) {
    heading("Identificación del paciente")
    field("Historia clínica n.º", p.document) // R-03: the document is the record number
    field("Apellidos y nombres", p.displayLabel) // R-08: the document for a catastrophic disease
    field("Documento", "${p.documentType?.let(::documentLabel) ?: "Documento"} ${p.document}")
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toKotlinLocalDate()
    field("Fecha de nacimiento", "${p.birthDate.toJavaLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))} (${p.ageOn(today)} años)")
    field("Sexo", p.sex?.let { if (it == Sex.FEMALE) "Femenino" else "Masculino" })
    field("Teléfono", p.phone)
    field("Correo", p.email)
    field("Dirección", p.address)
    field("Contacto de emergencia", listOfNotNull(p.emergencyName, p.emergencyRelation?.let { "($it)" }, p.emergencyPhone).joinToString(" "))
    if (p.legallyIncapable) field("Capacidad legal", "Declarado incapaz")
    field( // R-06: who signs for the patient
        "Representante legal",
        listOfNotNull(p.representativeName, p.representativeRelation?.let { "($it)" }, p.representativeDocument?.let { "C.I. $it" }, p.representativePhone).joinToString(" "),
    )
}

/**
 * One consultation. [receivedAt] is when a desktop sync brought it (null if made here). R-11 (F1 T6, A05): whoever may
 * create a record may back-date their own through sync, which can't be refused without breaking real copies, so a
 * copy that arrived more than [SYNC_LATE] after its time says so.
 */
private fun PdfWriter.consultation(c: Consultation, author: ResultRow?, receivedAt: Long?) {
    // R-11 (C26): a visit recorded with its day only prints the day, not a made-up 00:00.
    subheading("Consulta n.º ${c.id} · ${date(c.attendedAt ?: c.createdAt, time = !c.attendedDayOnly)}")
    // R-12: corrections are new versions; both stay, each saying which is which.
    c.replacesId?.let { text("Corrección de la consulta n.º $it.") }
    c.replacedById?.let { text("CORREGIDA: la versión vigente es la consulta n.º $it.") }
    field("Atendido por", authorLine(c, author))
    if (receivedAt != null && receivedAt - c.createdAt > SYNC_LATE.inWholeMilliseconds) {
        text("Registrada el ${date(c.createdAt)} (sincronizada el ${date(receivedAt)}).")
    }
    if (c.transcribedFromPaper) text("Transcrita del registro en papel el ${date(c.createdAt)}.")
    field("Motivo", c.reason)
    field("Antecedentes", c.history)
    field("Enfermedad actual", c.currentIllness)
    field("Signos vitales", vitalsLine(c.vitals))
    field("Examen físico", c.exam)
    c.diagnoses.forEach { d ->
        field("Diagnóstico", "${d.code} ${d.description} (${if (d.kind == DiagnosisKind.PRESUNTIVO) "presuntivo" else "definitivo"}, ${d.system} ${d.version})")
    }
    field("Plan", c.plan)
}

/** R-11, R-42: who wrote it, with their professional details when their profile has them. */
private fun authorLine(c: Consultation, author: ResultRow?): String = listOfNotNull(
    c.authorName ?: c.authorEmail,
    author?.get(Users.profession)?.let { professionLabel(Profession.valueOf(it)) },
    author?.get(Users.specialty),
    author?.get(Users.cedula)?.let { "cédula $it" },
    author?.get(Users.acessRegistration)?.let { "registro ACESS $it" },
).filter { it.isNotBlank() }.joinToString(" · ")

private fun vitalsLine(v: Vitals): String = listOfNotNull(
    if (v.systolic != null && v.diastolic != null) "PA ${v.systolic}/${v.diastolic} mmHg" else null,
    v.heartRate?.let { "FC $it lpm" },
    v.respiratoryRate?.let { "FR $it rpm" },
    v.temperature?.let { "T $it °C" },
    v.oxygenSaturation?.let { "SatO2 $it %" },
    v.weightKg?.let { "Peso $it kg" },
    v.heightCm?.let { "Talla $it cm" },
).joinToString(", ")

internal fun documentLabel(type: DocumentType) = when (type) {
    DocumentType.CEDULA -> "Cédula"
    DocumentType.PASAPORTE -> "Pasaporte"
    DocumentType.REFUGIADO -> "Documento de refugiado"
    DocumentType.SIN_DOCUMENTO -> "Código temporal" // R-02: patient without an ID document
}

internal fun professionLabel(p: Profession) = when (p) {
    Profession.MEDICINE -> "Medicina"
    Profession.DENTISTRY -> "Odontología"
    Profession.OBSTETRICS -> "Obstetricia"
    Profession.NURSING -> "Enfermería"
    Profession.PSYCHOLOGY -> "Psicología"
    Profession.OTHER -> null
}

/**
 * `GET /clinics/{id}/patients/{document}/pdf` (R-40). R-21: clinical data, so staff who don't see it get 403; a
 * clinic the account isn't in, or a patient it doesn't see, 404.
 */
fun Route.historyPdfRoutes(service: HistoryPdfService, clinics: ClinicService) {
    authenticate(AUTH_BEARER) {
        get("/clinics/{id}/patients/{document}/pdf") {
            val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
                ?: return@get call.respond(HttpStatusCode.NotFound)
            if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
            val pdf = service.render(clinics.visibleIds(clinic), call.parameters["document"].orEmpty(), call.owner)
                ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respondPdf(pdf, "historia")
        }
    }
}
