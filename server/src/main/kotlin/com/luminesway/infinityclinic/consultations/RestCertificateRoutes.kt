package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.RestCertificates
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
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.numberToSpanishWords
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.documentLabel
import com.luminesway.infinityclinic.patients.establishment
import com.luminesway.infinityclinic.patients.seesClinical
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.GALAPAGOS_ZONE
import com.luminesway.infinityclinic.pdf.PDF_ZONE
import com.luminesway.infinityclinic.pdf.respondPdf
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * R-44: rest certificates of the patients a clinic sees, each hanging from one of their consultations. R-12: only
 * reads and inserts; annulling one is issuing another with [RestCertificate.replacesId].
 */
class RestCertificateService(private val db: Database) {
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Created(val certificate: RestCertificate) : Outcome
        /** A08: [RestCertificate.uid] was already stored for this patient by the same author: that record, unchanged. */
        data class Existing(val certificate: RestCertificate) : Outcome
        /** A08: [RestCertificate.uid] is another patient's or another author's record. */
        data object UidTaken : Outcome
        data object NoPatient : Outcome
        /** [RestCertificate.consultationId] is not a consultation of this patient. */
        data object NoConsultation : Outcome
        data class Invalid(val errors: Set<RestCertificateError>) : Outcome
        /** [RestCertificate.replacesId] is not a certificate of this patient. */
        data object NoOriginal : Outcome
        data object AlreadyReplaced : Outcome
    }

    /**
     * Every certificate of a live patient among [clinicIds], annulled ones included, oldest first. Logs a READ (R-22).
     * With [syncPull] (the desktop sync, [com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER]) it logs [logSyncPull] instead (A02).
     */
    fun list(clinicIds: List<Long>, document: String, by: String, syncPull: Boolean = false): List<RestCertificate>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        logRead(by, clinicId, document, syncPull)
        certificatesOf(clinicId, document)
    }

    /**
     * Issues [c] for a live patient among [clinicIds] as [by], who works in [clinic] (their staff type there, R-21).
     * The day limit (R-44) uses [by]'s specialty and the typology of the branch where the consultation took place
     * (R-50). Logs a CREATE (R-22). [syncedAt]: the original time of [by]'s own certificate brought by a desktop sync
     * ([syncedCreatedAt]), kept with its [RestCertificate.issuer] copy (whose specialty then sets the limit).
     */
    fun create(clinic: Clinic, clinicIds: List<Long>, document: String, c: RestCertificate, by: String, syncedAt: Long? = null): Outcome = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        when (val m = uidMatch(c.uid, RestCertificates.uid, RestCertificates.id, RestCertificates.clinicId, RestCertificates.document, RestCertificates.authorEmail, clinicId, key.documents, by)) {
            // A08: sent again (a retry, a double click, a second sync): the stored one, with no new log line (R-22).
            is UidMatch.Same -> return@transaction Outcome.Existing(certificatesOf(clinicId, document).single { it.id == m.id })
            UidMatch.Taken -> return@transaction Outcome.UidTaken
            UidMatch.None -> {}
        }
        val consultation = toConsultations(
            Consultations.selectAll().where {
                (Consultations.id eq c.consultationId) and (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document))
            }.toList(),
        ).singleOrNull() ?: return@transaction Outcome.NoConsultation
        val typology = consultation.branchId?.let { id -> Branches.selectAll().where { Branches.id eq id }.singleOrNull() }
            ?.get(Branches.typology)?.let { Typology.valueOf(it) }
        // R-11: the limit uses the specialty in the copy stored with the certificate.
        val issuer = c.issuer.orProfileOf(by, syncedAt != null)
        val created = syncedAt ?: System.currentTimeMillis()
        val errors = validateInEcuador(consultation.attendedAt ?: consultation.createdAt, created) { attendedOn, issuedOn ->
            c.validate(clinic.myStaffType, issuer.specialty, typology, consultation.diagnoses, attendedOn, issuedOn)
        }
        if (errors.isNotEmpty()) return@transaction Outcome.Invalid(errors)
        c.replacesId?.let { original ->
            RestCertificates.selectAll()
                .where { (RestCertificates.id eq original) and (RestCertificates.clinicId eq clinicId) and (RestCertificates.document inList documentsOf(clinicId, document)) }
                .singleOrNull() ?: return@transaction Outcome.NoOriginal
            if (!RestCertificates.selectAll().where { RestCertificates.replacesId eq original }.empty()) return@transaction Outcome.AlreadyReplaced
        }
        // The consultation's own copy of the diagnosis, whatever description was sent.
        val dx = consultation.diagnoses.first { it.code == c.diagnosis.code }
        val id = RestCertificates.insert {
            it[RestCertificates.uid] = c.uid ?: newUid()
            it[consultationId] = consultation.id
            it[RestCertificates.clinicId] = clinicId
            it[RestCertificates.document] = document
            it[authorEmail] = by
            it[createdAt] = created
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
            it[fromDate] = c.from.toString()
            it[toDate] = c.to.toString()
            it[diagnosisCode] = dx.code
            it[diagnosisDescription] = dx.description
            it[diagnosisKind] = dx.kind.name
            it[diagnosisSystem] = dx.system
            it[diagnosisVersion] = dx.version
            it[hospitalizedFrom] = c.hospitalizedFrom?.toString()
            it[hospitalizedTo] = c.hospitalizedTo?.toString()
            it[deliveredOn] = c.deliveredOn?.toString()
            it[symptomatic] = c.symptomatic
            it[employer] = c.employer
            it[jobTitle] = c.jobTitle
            it[replacesId] = c.replacesId
            RestCertificates.issuer.write(it, issuer)
        }[RestCertificates.id]
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(certificatesOf(clinicId, document).single { it.id == id })
    }

    /**
     * Certificate [id] of a live patient among [clinicIds] as a [confidentialPdf] on the clinic's letterhead, logged as
     * a PRINT by [by] (R-22). Null, and nothing logged, if there is no such certificate.
     */
    fun pdf(clinicIds: List<Long>, document: String, id: Long, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        val cert = certificatesOf(clinicId, document).singleOrNull { it.id == id } ?: return@transaction null
        val patientRow = patients.patientRows.selectAll()
            .where { (Patients.clinicId eq clinicId) and (Patients.document eq document) }.single()
        val patient = patients.toPatient(patientRow)
        val clinic = Clinics.selectAll().where { Clinics.id eq clinicId }.single()
        val branchId = Consultations.selectAll().where { Consultations.id eq cert.consultationId }.single()[Consultations.branchId]
        val branch = branchId?.let { b -> Branches.selectAll().where { Branches.id eq b }.singleOrNull() }
        val issuer = RestCertificates.selectAll().where { RestCertificates.id eq id }.single().issuer(RestCertificates.issuer, cert.authorEmail)
        logAccess(by, clinicId, document, AccessAction.PRINT, now)
        // R-40: «Certificado» only in the metadata, nothing identifying.
        confidentialPdf("Certificado", now, branchZone(branch)) {
            title("Certificado médico de reposo")
            // R-12: an annulled certificate still prints, but says so first.
            cert.replacedById?.let { text("ANULADO: reemplazado por el certificado n.º $it.") }
            cert.replacesId?.let { text("Reemplaza y anula el certificado n.º $it.") }
            field("Certificado n.º", cert.id.toString())
            establishment(clinic, branch)
            val place = branch?.get(Branches.city)?.takeIf { it.isNotBlank() } ?: branch?.get(Branches.address)
            field("Lugar y fecha", listOfNotNull(place?.takeIf { it.isNotBlank() }, date(cert.createdAt, time = false)).joinToString(", "))

            heading("Paciente")
            field("Apellidos y nombres", patient.displayLabel) // R-08: the document for a catastrophic disease
            field(patient.documentType?.let(::documentLabel) ?: "Documento", patient.document)
            field("Historia clínica n.º", patient.document) // R-03: the document is the record number
            field("Dirección", patient.address)
            field("Teléfono", patient.phone)
            field("Empresa", cert.employer)
            field("Puesto de trabajo", cert.jobTitle)

            heading("Reposo")
            field("Diagnóstico", "${cert.diagnosis.code} ${cert.diagnosis.description} (${cert.diagnosis.system} ${cert.diagnosis.version})")
            // R-44: days in numbers and words, from and to; never hours.
            field("Días de reposo", "${cert.days} (${numberToSpanishWords(cert.days)}) ${if (cert.days == 1) "día" else "días"}")
            field("Desde", day(cert.from))
            field("Hasta", day(cert.to))
            field("Fecha de ingreso", cert.hospitalizedFrom?.let(::day))
            field("Fecha de parto", cert.deliveredOn?.let(::day))
            field("Fecha de alta", cert.hospitalizedTo?.let(::day))
            field("Presenta síntomas", cert.symptomatic?.let { if (it) "Sí" else "No" })

            issuerSection(issuer, cert.authorEmail) // R-42, as when issued (R-11)
            text("\n\n\nFirma y sello: ______________________________")
        }
    }

    private fun certificatesOf(clinicId: Long, document: String): List<RestCertificate> {
        val rows = RestCertificates.selectAll()
            .where { (RestCertificates.clinicId eq clinicId) and (RestCertificates.document inList documentsOf(clinicId, document)) }
            .orderBy(RestCertificates.id, SortOrder.ASC).toList()
        return toRestCertificates(rows)
    }
}

/**
 * [rows] of [RestCertificates] with their author's name, each knowing which row annuls it (all versions must be among
 * [rows]). Runs in the caller's transaction; also used by the exports (R-33, R-41).
 */
internal fun toRestCertificates(rows: List<ResultRow>): List<RestCertificate> {
    // R-12: "annulled" is derived from the replacement pointing back, so the original row is never touched.
    val replacedBy = rows.mapNotNull { r -> r[RestCertificates.replacesId]?.let { it to r[RestCertificates.id] } }.toMap()
    val names = Users.selectAll().where { Users.email inList rows.map { it[RestCertificates.authorEmail] }.distinct() }
        .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
    return rows.map { r ->
        RestCertificate(
            consultationId = r[RestCertificates.consultationId],
            from = LocalDate.parse(r[RestCertificates.fromDate]),
            to = LocalDate.parse(r[RestCertificates.toDate]),
            diagnosis = Diagnosis(
                r[RestCertificates.diagnosisCode], r[RestCertificates.diagnosisDescription],
                DiagnosisKind.valueOf(r[RestCertificates.diagnosisKind]),
                r[RestCertificates.diagnosisSystem], r[RestCertificates.diagnosisVersion],
            ),
            hospitalizedFrom = r[RestCertificates.hospitalizedFrom]?.let(LocalDate::parse),
            hospitalizedTo = r[RestCertificates.hospitalizedTo]?.let(LocalDate::parse),
            deliveredOn = r[RestCertificates.deliveredOn]?.let(LocalDate::parse),
            symptomatic = r[RestCertificates.symptomatic],
            employer = r[RestCertificates.employer],
            jobTitle = r[RestCertificates.jobTitle],
            replacesId = r[RestCertificates.replacesId],
            id = r[RestCertificates.id],
            clinicId = r[RestCertificates.clinicId],
            document = r[RestCertificates.document],
            authorEmail = r[RestCertificates.authorEmail],
            authorName = r[RestCertificates.issuer.name] ?: names[r[RestCertificates.authorEmail]],
            createdAt = r[RestCertificates.createdAt],
            replacedById = replacedBy[r[RestCertificates.id]],
            issuer = r.issuer(RestCertificates.issuer, r[RestCertificates.authorEmail]),
            uid = r[RestCertificates.uid],
        )
    }
}

/** Ecuador's two time zones: the mainland ([PDF_ZONE], UTC-5) and Galápagos ([GALAPAGOS_ZONE], UTC-6). */
private val ECUADOR_ZONES = listOf(PDF_ZONE, GALAPAGOS_ZONE)

/**
 * R-44, R-11: [validate] (the core check, given the day of the visit and the day of issue) passes if it passes with
 * both days taken in either of [ECUADOR_ZONES]; otherwise the mainland's errors. [attendedAt] and [issuedAt] are epoch
 * millis.
 *
 * The app checks the days in the device's zone. Near midnight a device in Galápagos is still on the day before the
 * mainland, so checking only in mainland time would reject a start date (or a visit day) the app allowed, the
 * same evening the patient was seen. Accepting either Ecuador zone keeps app and server in agreement without
 * loosening the rule further: no start before the visit nor after the day of issue (or the day after the visit) in
 * any Ecuador time. A device set to a zone outside Ecuador can still disagree; the rule is Ecuador's.
 */
internal fun validateInEcuador(
    attendedAt: Long,
    issuedAt: Long,
    validate: (attendedOn: LocalDate, issuedOn: LocalDate) -> Set<RestCertificateError>,
): Set<RestCertificateError> {
    fun day(millis: Long, zone: ZoneId) = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toKotlinLocalDate()
    val results = ECUADOR_ZONES.map { validate(day(attendedAt, it), day(issuedAt, it)) }
    return results.firstOrNull { it.isEmpty() } ?: results.first()
}

private fun day(d: LocalDate): String = d.toJavaLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

/**
 * `GET|POST /clinics/{id}/patients/{document}/rest-certificates` and `GET …/{certificateId}/pdf` (R-44). R-12: no PUT
 * or DELETE. R-21: clinical data, so staff who don't see it get 403; so does anyone who can't issue certificates
 * ([maxRestDays] null) on POST. A clinic the account isn't in, or a patient it doesn't see, 404.
 */
fun Route.restCertificateRoutes(service: RestCertificateService, clinics: ClinicService) {
    authenticate(AUTH_BEARER) {
        route("/clinics/{id}/patients/{document}/rest-certificates") {
            val scope = { call: ApplicationCall ->
                call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }?.let { it to clinics.visibleIds(it) }
            }
            get {
                val (clinic, visible) = scope(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                call.respond(service.list(visible, call.parameters["document"].orEmpty(), call.owner, call.syncPull) ?: return@get call.respond(HttpStatusCode.NotFound))
            }
            post {
                val (clinic, visible) = scope(call) ?: return@post call.respond(HttpStatusCode.NotFound)
                if (!clinic.seesClinical) return@post call.respond(HttpStatusCode.Forbidden)
                val sent = call.receive<RestCertificate>().cleaned()
                requireValidUids(sent.uid)
                val syncedAt = call.syncedCreatedAt(sent.authorEmail)
                when (val outcome = retryingUidRace { service.create(clinic, visible, call.parameters["document"].orEmpty(), sent, call.owner, syncedAt) }) {
                    is RestCertificateService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.certificate)
                    is RestCertificateService.Outcome.Existing -> call.respond(outcome.certificate)
                    RestCertificateService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                    RestCertificateService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                    RestCertificateService.Outcome.NoConsultation -> call.respond(HttpStatusCode.BadRequest, listOf("CONSULTATION_NOT_FOUND"))
                    is RestCertificateService.Outcome.Invalid -> call.respond(
                        if (RestCertificateError.NOT_ALLOWED in outcome.errors) HttpStatusCode.Forbidden else HttpStatusCode.BadRequest,
                        outcome.errors.map { it.name },
                    )
                    RestCertificateService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                    RestCertificateService.Outcome.AlreadyReplaced -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_REPLACED"))
                }
            }
            get("/{certificateId}/pdf") {
                val (clinic, visible) = scope(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                val id = call.parameters["certificateId"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val pdf = service.pdf(visible, call.parameters["document"].orEmpty(), id, call.owner)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respondPdf(pdf, "certificado")
            }
        }
    }
}
