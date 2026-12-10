package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.ConsentAttachments
import com.luminesway.infinityclinic.Consents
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
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.isPngOrJpeg
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.documentLabel
import com.luminesway.infinityclinic.patients.establishment
import com.luminesway.infinityclinic.patients.needsRepresentative
import com.luminesway.infinityclinic.patients.seesClinical
import com.luminesway.infinityclinic.patients.today
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.respondPdf
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.Base64

/**
 * R-15: informed consents (form 024) of the patients a clinic sees, each taken in one of their consultations. R-12:
 * only reads and inserts; revoking is adding a [ConsentStatus.REVOCADO] record with [Consent.replacesId], and the
 * signed scan is added once.
 */
/** The [Consents] representative columns' sizes: name, document, relation, phone. */
private val REPRESENTATIVE_LENGTHS = listOf(200, 32, 80, 40)

class ConsentService(private val db: Database) {
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Created(val consent: Consent) : Outcome
        /** A08: [Consent.uid] was already stored for this patient by the same author: that record, unchanged. */
        data class Existing(val consent: Consent) : Outcome
        /** A08: [Consent.uid] is another patient's or another author's record. */
        data object UidTaken : Outcome
        data object NoPatient : Outcome
        /** [Consent.consultationId] is not a consultation of this patient. */
        data object NoConsultation : Outcome
        data class Invalid(val errors: Set<ConsentError>) : Outcome
        /** [Consent.replacesId] is not an accepted consent of this patient. */
        data object NoOriginal : Outcome
        data object AlreadyRevoked : Outcome
    }

    sealed interface Attached {
        data class Done(val attachment: ConsentAttachment) : Attached
        data object NoConsent : Attached
        data class Invalid(val errors: Set<ConsentError>) : Attached
        data object AlreadyAttached : Attached
    }

    /**
     * Every consent of a live patient among [clinicIds], revocations included, oldest first. Logs a READ (R-22).
     * With [syncPull] (the desktop sync, [com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER]) it logs [logSyncPull] instead (A02).
     */
    fun list(clinicIds: List<Long>, document: String, by: String, syncPull: Boolean = false): List<Consent>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        logRead(by, clinicId, document, syncPull)
        consentsOf(clinicId, document)
    }

    /**
     * Records [c] for a live patient among [clinicIds] as [by]. AM 5316: a minor or legally incapable patient consents
     * through the representative on their record (R-06), copied into the consent; without one it is refused. Logs a
     * CREATE (R-22). [syncedAt]: the original time of [by]'s own consent brought by a desktop sync ([syncedCreatedAt]),
     * kept with its [Consent.issuer] and representative copies instead of now, the profile now and the record now.
     */
    fun create(clinicIds: List<Long>, document: String, c: Consent, by: String, syncedAt: Long? = null): Outcome = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        when (val m = uidMatch(c.uid, Consents.uid, Consents.id, Consents.clinicId, Consents.document, Consents.authorEmail, clinicId, key.documents, by)) {
            // A08: sent again (a retry, a double click, a second sync): the stored one, with no new log line (R-22).
            is UidMatch.Same -> return@transaction Outcome.Existing(consentsOf(clinicId, document).single { it.id == m.id })
            UidMatch.Taken -> return@transaction Outcome.UidTaken
            UidMatch.None -> {}
        }
        Consultations.selectAll()
            .where { (Consultations.id eq c.consultationId) and (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document)) }
            .singleOrNull() ?: return@transaction Outcome.NoConsultation
        val patient = patients.toPatient(
            patients.patientRows.selectAll().where { (Patients.clinicId eq clinicId) and (Patients.document eq document) }.single(),
        )
        val today = today()
        // R-06, R-11: a synced consent brings the representative copied where it was taken, checked there and then;
        // it is kept as it came, like its issuer, not taken again from this server's record of the patient.
        val synced = syncedAt != null
        val sentRepresentative = listOf(c.representativeName, c.representativeDocument, c.representativeRelation, c.representativePhone)
        val errors = c.validate(!synced && patient.missingRepresentative(today)) +
            if (synced && sentRepresentative.zip(REPRESENTATIVE_LENGTHS).any { (v, max) -> (v?.length ?: 0) > max }) setOf(ConsentError.FIELD_TOO_LONG) else emptySet()
        if (errors.isNotEmpty()) return@transaction Outcome.Invalid(errors)
        c.replacesId?.let { original ->
            Consents.selectAll().where {
                (Consents.id eq original) and (Consents.clinicId eq clinicId) and (Consents.document inList documentsOf(clinicId, document)) and
                    (Consents.status eq ConsentStatus.ACEPTADO.name)
            }.singleOrNull() ?: return@transaction Outcome.NoOriginal
            if (!Consents.selectAll().where { Consents.replacesId eq original }.empty()) return@transaction Outcome.AlreadyRevoked
        }
        val representative = when {
            synced -> sentRepresentative
            needsRepresentative(patient.birthDate, patient.legallyIncapable, today) ->
                listOf(patient.representativeName, patient.representativeDocument, patient.representativeRelation, patient.representativePhone)
            else -> listOf(null, null, null, null)
        }
        val id = Consents.insert {
            it[Consents.uid] = c.uid ?: newUid()
            it[consultationId] = c.consultationId
            it[Consents.clinicId] = clinicId
            it[Consents.document] = document
            it[authorEmail] = by
            it[createdAt] = syncedAt ?: System.currentTimeMillis()
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
            it[status] = c.status.name
            it[procedure] = c.procedure?.let { p -> Json.encodeToString(p) }
            it[refusedToSign] = c.refusedToSign
            it[witnessName] = c.witnessName
            it[witnessDocument] = c.witnessDocument
            it[representativeName] = representative[0]
            it[representativeDocument] = representative[1]
            it[representativeRelation] = representative[2]
            it[representativePhone] = representative[3]
            it[replacesId] = c.replacesId
            Consents.issuer.write(it, c.issuer.orProfileOf(by, syncedAt != null))
        }[Consents.id]
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(consentsOf(clinicId, document).single { it.id == id })
    }

    /**
     * Adds the signed scan [data] (Base64) to consent [id], once (R-12). Logs a CREATE by [by] (R-22). [syncedAt]: when
     * [by] added it on another server, for a desktop sync ([syncedCreatedAt]).
     */
    fun attach(clinicIds: List<Long>, document: String, id: Long, data: String, by: String, syncedAt: Long? = null): Attached = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Attached.NoConsent
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        consentRow(clinicId, document, id) ?: return@transaction Attached.NoConsent
        val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull()
        val errors = consentAttachmentErrors(bytes)
        if (errors.isNotEmpty() || bytes == null) return@transaction Attached.Invalid(errors)
        if (!ConsentAttachments.selectAll().where { ConsentAttachments.consentId eq id }.empty()) return@transaction Attached.AlreadyAttached
        val now = syncedAt ?: System.currentTimeMillis()
        val stored = Base64.getEncoder().encodeToString(bytes)
        ConsentAttachments.insert {
            it[consentId] = id
            it[ConsentAttachments.data] = stored
            it[uploadedBy] = by
            it[uploadedAt] = now
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
        }
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Attached.Done(ConsentAttachment(stored, id, by, now))
    }

    /**
     * The scan of consent [id] and its content type, logged as a READ by [by] (R-22); null if there is none.
     * With [syncPull] (the desktop sync copying it) it logs [logSyncPull] instead (A02).
     */
    fun attachment(clinicIds: List<Long>, document: String, id: Long, by: String, syncPull: Boolean = false): Pair<ByteArray, ContentType>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        consentRow(clinicId, document, id) ?: return@transaction null
        val data = ConsentAttachments.selectAll().where { ConsentAttachments.consentId eq id }.singleOrNull()
            ?.get(ConsentAttachments.data) ?: return@transaction null
        logRead(by, clinicId, document, syncPull)
        val bytes = Base64.getDecoder().decode(data)
        bytes to when {
            isPdf(bytes) -> ContentType.Application.Pdf
            isPngOrJpeg(bytes) && bytes[0] == 0x89.toByte() -> ContentType.Image.PNG
            else -> ContentType.Image.JPEG
        }
    }

    /**
     * Consent [id] of a live patient among [clinicIds] as form 024 in a [confidentialPdf] on the clinic's letterhead,
     * to print and sign; logged as a PRINT by [by] (R-22). Null, and nothing logged, if there is no such consent.
     */
    fun pdf(clinicIds: List<Long>, document: String, id: Long, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val clinicId = key.clinicId
        val document = key.document // A16: the current one for new rows and log lines; reads take key.documents
        val all = consentsOf(clinicId, document)
        val consent = all.singleOrNull { it.id == id } ?: return@transaction null
        // A revocation prints the procedure of the consent it revokes.
        val original = consent.replacesId?.let { r -> all.single { it.id == r } }
        val procedure = (original ?: consent).procedure
        val patient = patients.toPatient(
            patients.patientRows.selectAll().where { (Patients.clinicId eq clinicId) and (Patients.document eq document) }.single(),
        )
        val clinic = Clinics.selectAll().where { Clinics.id eq clinicId }.single()
        val branchId = Consultations.selectAll().where { Consultations.id eq consent.consultationId }.single()[Consultations.branchId]
        val branch = branchId?.let { b -> Branches.selectAll().where { Branches.id eq b }.singleOrNull() }
        val issuer = consentRow(clinicId, document, id)!!.issuer(Consents.issuer, consent.authorEmail)
        logAccess(by, clinicId, document, AccessAction.PRINT, now)
        // R-40: «Consentimiento» only in the metadata, nothing identifying.
        confidentialPdf("Consentimiento", now, branchZone(branch)) {
            title("Consentimiento informado")
            consent.replacedById?.let { r ->
                text("REVOCADO el ${date(all.single { it.id == r }.createdAt)} (registro n.º $r).")
            }
            field("Registro n.º", consent.id.toString())

            heading("A. Datos generales")
            field("Procedimiento", procedure?.title)
            establishment(clinic, branch)
            field("Servicio", procedure?.service)
            field("Fecha y hora", date(consent.createdAt))
            field("Apellidos y nombres del paciente", patient.displayLabel) // R-08: the document for a catastrophic disease
            field(patient.documentType?.let(::documentLabel) ?: "Documento", patient.document)
            field("Historia clínica n.º", patient.document) // R-03: the document is the record number
            field("Tipo de atención", procedure?.setting?.let { if (it == CareSetting.INTERNACION) "Internación" else "Ambulatoria" })

            if (procedure != null) {
                heading("B. Procedimiento")
                field("Tipo", if (procedure.kind == ProcedureKind.DIAGNOSTICO) "Diagnóstico" else "Terapéutico")
                field("En qué consiste", procedure.description)
                field("Cómo se realiza", procedure.howPerformed)
                field("Duración aproximada", procedure.duration)
                heading("C. Beneficios y riesgos")
                field("Beneficios", procedure.benefits)
                field("Riesgos frecuentes", procedure.frequentRisks)
                field("Riesgos poco frecuentes", procedure.rareRisks)
                field("Riesgos específicos del paciente", procedure.patientRisks)
                heading("D. Alternativas")
                text(procedure.alternatives)
                heading("E. Manejo posterior al procedimiento")
                text(procedure.aftercare)
                heading("F. Consecuencias de no realizar el procedimiento")
                text(procedure.consequences)
            }

            when (consent.status) {
                ConsentStatus.ACEPTADO -> {
                    heading("G. Declaratoria de consentimiento informado")
                    text("\"$CONSENT_DECLARATION_TEXT\".")
                }
                ConsentStatus.NEGADO -> {
                    heading("H. Negativa del consentimiento informado")
                    text("\"$CONSENT_REFUSAL_TEXT\".")
                }
                ConsentStatus.REVOCADO -> {
                    heading("I. Revocatoria del consentimiento informado")
                    text("\"$CONSENT_REVOCATION_TEXT\".")
                    field("Fecha del consentimiento revocado", original?.let { date(it.createdAt) })
                    field("Fecha de la revocatoria", date(consent.createdAt))
                }
            }

            // AM 5316, §2: the representative signs for a minor or someone legally incapable.
            if (consent.representativeName != null) {
                heading("Firma del representante legal")
                field("Nombre", consent.representativeName)
                field("Cédula", consent.representativeDocument)
                field("Parentesco", consent.representativeRelation)
                field("Teléfono", consent.representativePhone)
            } else {
                heading("Firma del paciente")
                field("Nombre", patient.displayLabel)
                field("Cédula", patient.document)
            }
            if (consent.refusedToSign) {
                text("El paciente se negó a firmar.")
            } else {
                text("\n\nFirma: ______________________________")
                // The fingerprint stays on paper: biometric data is never digitized here.
                text("Huella (si no sabe firmar): ______________________________")
            }
            if (consent.refusedToSign) {
                heading("Testigo")
                field("Nombre", consent.witnessName)
                field("Cédula", consent.witnessDocument)
                text("\n\nFirma: ______________________________")
            }

            issuerSection(issuer, consent.authorEmail) // R-42, as when recorded (R-11)
            text("\n\nFirma, sello y código: ______________________________")
            if (consent.status == ConsentStatus.ACEPTADO) {
                text("\nAnestesiólogo, si interviene. Firma, sello y código: ______________________________")
            }
        }
    }

    private fun consentRow(clinicId: Long, document: String, id: Long): ResultRow? = Consents.selectAll()
        .where { (Consents.id eq id) and (Consents.clinicId eq clinicId) and (Consents.document inList documentsOf(clinicId, document)) }.singleOrNull()

    private fun consentsOf(clinicId: Long, document: String): List<Consent> = toConsents(
        Consents.selectAll().where { (Consents.clinicId eq clinicId) and (Consents.document inList documentsOf(clinicId, document)) }
            .orderBy(Consents.id, SortOrder.ASC).toList(),
    )
}

/**
 * [rows] of [Consents], each knowing which row revokes it (all versions must be among [rows]) and whether its scan was
 * added. Runs in the caller's transaction; also used by the exports (R-33, R-41).
 */
internal fun toConsents(rows: List<ResultRow>): List<Consent> {
    // R-12: "revoked" is derived from the revocation pointing back, so the original row is never touched.
    val revokedBy = rows.mapNotNull { r -> r[Consents.replacesId]?.let { it to r[Consents.id] } }.toMap()
    val ids = rows.map { it[Consents.id] }
    val attached = ConsentAttachments.selectAll().where { ConsentAttachments.consentId inList ids }.associateBy { it[ConsentAttachments.consentId] }
    val names = Users.selectAll().where { Users.email inList rows.map { it[Consents.authorEmail] }.distinct() }
        .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
    return rows.map { r ->
        Consent(
            consultationId = r[Consents.consultationId],
            status = ConsentStatus.valueOf(r[Consents.status]),
            procedure = r[Consents.procedure]?.let { Json.decodeFromString<ConsentProcedure>(it) },
            refusedToSign = r[Consents.refusedToSign],
            witnessName = r[Consents.witnessName],
            witnessDocument = r[Consents.witnessDocument],
            replacesId = r[Consents.replacesId],
            id = r[Consents.id],
            clinicId = r[Consents.clinicId],
            document = r[Consents.document],
            authorEmail = r[Consents.authorEmail],
            authorName = r[Consents.issuer.name] ?: names[r[Consents.authorEmail]],
            createdAt = r[Consents.createdAt],
            representativeName = r[Consents.representativeName],
            representativeDocument = r[Consents.representativeDocument],
            representativeRelation = r[Consents.representativeRelation],
            representativePhone = r[Consents.representativePhone],
            replacedById = revokedBy[r[Consents.id]],
            hasAttachment = r[Consents.id] in attached,
            issuer = r.issuer(Consents.issuer, r[Consents.authorEmail]),
            attachedBy = attached[r[Consents.id]]?.get(ConsentAttachments.uploadedBy),
            attachedAt = attached[r[Consents.id]]?.get(ConsentAttachments.uploadedAt),
            uid = r[Consents.uid],
        )
    }
}

/** [rows] of [ConsentAttachments] as sent to the exports (R-33, R-41). */
internal fun toConsentAttachments(rows: List<ResultRow>): List<ConsentAttachment> = rows.map {
    ConsentAttachment(it[ConsentAttachments.data], it[ConsentAttachments.consentId], it[ConsentAttachments.uploadedBy], it[ConsentAttachments.uploadedAt])
}

/**
 * `GET|POST /clinics/{id}/patients/{document}/consents`, `GET …/{consentId}/pdf` and `GET|POST …/{consentId}/attachment`
 * (R-15). R-12: no PUT or DELETE. R-21: clinical data, so staff who don't see it get 403; recording or revoking a
 * consent is for the professionals responsible for a procedure ([recordsConsents]: medicine, dentistry, obstetrics, psychology), others
 * get 403. Anyone who sees clinical data may add the scan. A clinic the account isn't in, or a patient it doesn't see, 404.
 */
fun Route.consentRoutes(service: ConsentService, clinics: ClinicService) {
    authenticate(AUTH_BEARER) {
        route("/clinics/{id}/patients/{document}/consents") {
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
                if (!clinic.myStaffType.recordsConsents) return@post call.respond(HttpStatusCode.Forbidden)
                val sent = call.receive<Consent>().cleaned()
                requireValidUids(sent.uid)
                val syncedAt = call.syncedCreatedAt(sent.authorEmail)
                when (val outcome = retryingUidRace { service.create(visible, call.parameters["document"].orEmpty(), sent, call.owner, syncedAt) }) {
                    is ConsentService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.consent)
                    is ConsentService.Outcome.Existing -> call.respond(outcome.consent)
                    ConsentService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                    ConsentService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                    ConsentService.Outcome.NoConsultation -> call.respond(HttpStatusCode.BadRequest, listOf("CONSULTATION_NOT_FOUND"))
                    is ConsentService.Outcome.Invalid -> call.respond(HttpStatusCode.BadRequest, outcome.errors.map { it.name })
                    ConsentService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                    ConsentService.Outcome.AlreadyRevoked -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_REVOKED"))
                }
            }
            route("/{consentId}") {
                get("/pdf") {
                    val (clinic, visible) = scope(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                    if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                    val id = call.parameters["consentId"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                    val pdf = service.pdf(visible, call.parameters["document"].orEmpty(), id, call.owner)
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondPdf(pdf, "consentimiento")
                }
                get("/attachment") {
                    val (clinic, visible) = scope(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                    if (!clinic.seesClinical) return@get call.respond(HttpStatusCode.Forbidden)
                    val id = call.parameters["consentId"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                    val (bytes, type) = service.attachment(visible, call.parameters["document"].orEmpty(), id, call.owner, call.syncPull)
                        ?: return@get call.respond(HttpStatusCode.NotFound)
                    call.respondBytes(bytes, type)
                }
                post("/attachment") {
                    val (clinic, visible) = scope(call) ?: return@post call.respond(HttpStatusCode.NotFound)
                    if (!clinic.seesClinical) return@post call.respond(HttpStatusCode.Forbidden)
                    val id = call.parameters["consentId"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
                    val sent = call.receive<ConsentAttachment>()
                    val syncedAt = call.syncedCreatedAt(sent.uploadedBy)
                    when (val outcome = service.attach(visible, call.parameters["document"].orEmpty(), id, sent.data, call.owner, syncedAt)) {
                        is ConsentService.Attached.Done -> call.respond(HttpStatusCode.Created, outcome.attachment.copy(data = ""))
                        ConsentService.Attached.NoConsent -> call.respond(HttpStatusCode.NotFound)
                        is ConsentService.Attached.Invalid -> call.respond(HttpStatusCode.BadRequest, outcome.errors.map { it.name })
                        ConsentService.Attached.AlreadyAttached -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_ATTACHED"))
                    }
                }
            }
        }
    }
}
