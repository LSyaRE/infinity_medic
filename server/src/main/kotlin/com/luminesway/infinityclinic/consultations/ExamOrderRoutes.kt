package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.ConsultationDiagnoses
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.ExamOrders
import com.luminesway.infinityclinic.ExamResults
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.UidMatch
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.logRead
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.clinics.visibleClinics
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.documentLabel
import com.luminesway.infinityclinic.patients.documentsOf
import com.luminesway.infinityclinic.patients.establishment
import com.luminesway.infinityclinic.patients.patientKey
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import com.luminesway.infinityclinic.pdf.respondPdf
import com.luminesway.infinityclinic.requireValidUids
import com.luminesway.infinityclinic.retryingUidRace
import com.luminesway.infinityclinic.uidMatch
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.Base64

/**
 * F9: laboratory and imaging orders (forms 010 / 012) of the patients a clinic sees, and their scanned results.
 * R-12: only reads and inserts; annulling is a new row, a result is added once. Each order belongs to its patient's
 * clinic, which may be another sharing clinic of the owner. Every read or write is logged in the same transaction (R-22).
 */
class ExamOrderService(private val db: Database) {
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Created(val order: ExamOrder) : Outcome
        /** A08: [ExamOrder.uid] was already stored for this patient by the same author: that record, unchanged. */
        data class Existing(val order: ExamOrder) : Outcome
        /** A08: [ExamOrder.uid] is another patient's or another author's record. */
        data object UidTaken : Outcome
        data object NoPatient : Outcome
        /** [ExamOrder.consultationId] is not a consultation of this patient. */
        data object NoConsultation : Outcome
        /** [ExamOrder.replacesId] is not an order in force of this patient. */
        data object NoOriginal : Outcome
        data object AlreadyAnnulled : Outcome
        /** The original is someone else's and the account isn't the clinic's administrator ([mayBeAnnulledBy]). */
        data object NotAllowed : Outcome
        /** R-42 (F3): the orderer's profile lacks something [gaps] asks for. */
        data object ProfileIncomplete : Outcome
    }

    sealed interface Attached {
        data class Done(val result: ExamResult) : Attached
        data object NoOrder : Attached
        data class Invalid(val errors: Set<ExamOrderError>) : Attached
        /** A result is already there, or the order is annulled (or is itself an annulment). */
        data object Refused : Attached
    }

    /** Every order of a live patient among [clinicIds], annulments included. Logs a READ (R-22). Null: no patient. */
    fun list(clinicIds: List<Long>, document: String, by: String, syncPull: Boolean = false): List<ExamOrder>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        logRead(by, key.clinicId, key.document, syncPull)
        toExamOrders(rowsOf(key.clinicId, key.document))
    }

    /**
     * Stores [o] (validated and cleaned) for a live patient among [clinicIds], written by [by] now (R-11), and logs a
     * CREATE (R-22). The diagnosis is the consultation's copy of the code sent, or its first one (R-13). An annulment
     * keeps no exams and hangs from the original's consultation; it is for the original's author or, with
     * [isClinicAdmin], the administrator. [syncedAt]: the original time of [by]'s own order brought by a desktop sync.
     */
    fun create(
        clinicIds: List<Long>, document: String, o: ExamOrder, by: String, syncedAt: Long? = null, isClinicAdmin: Boolean = false,
    ): Outcome = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Outcome.NoPatient
        val clinicId = key.clinicId
        val document = key.document
        when (val m = uidMatch(o.uid, ExamOrders.uid, ExamOrders.id, ExamOrders.clinicId, ExamOrders.document, ExamOrders.authorEmail, clinicId, key.documents, by)) {
            is UidMatch.Same -> return@transaction Outcome.Existing(toExamOrders(rowsOf(clinicId, document)).single { it.id == m.id })
            UidMatch.Taken -> return@transaction Outcome.UidTaken
            UidMatch.None -> {}
        }
        val original = o.replacesId?.let { id ->
            val row = rowsOf(clinicId, document).singleOrNull { it[ExamOrders.id] == id }
            if (row == null || row[ExamOrders.status] != ExamOrderStatus.SOLICITADA.name) return@transaction Outcome.NoOriginal
            if (!ExamOrders.selectAll().where { ExamOrders.replacesId eq id }.empty()) return@transaction Outcome.AlreadyAnnulled
            if (!ExamOrder(0, authorEmail = row[ExamOrders.authorEmail]).mayBeAnnulledBy(by, isClinicAdmin)) return@transaction Outcome.NotAllowed
            row
        }
        val annulling = o.status == ExamOrderStatus.ANULADA
        val consultationId = if (annulling) original!![ExamOrders.consultationId] else o.consultationId
        Consultations.selectAll()
            .where { (Consultations.id eq consultationId) and (Consultations.clinicId eq clinicId) and (Consultations.document inList documentsOf(clinicId, document)) }
            .singleOrNull() ?: return@transaction Outcome.NoConsultation
        val diagnoses = ConsultationDiagnoses.selectAll().where { ConsultationDiagnoses.consultationId eq consultationId }
            .orderBy(ConsultationDiagnoses.position).map {
                Diagnosis(
                    it[ConsultationDiagnoses.code], it[ConsultationDiagnoses.description], DiagnosisKind.valueOf(it[ConsultationDiagnoses.kind]),
                    it[ConsultationDiagnoses.system], it[ConsultationDiagnoses.version],
                )
            }
        val diagnosis = if (annulling) null else diagnoses.firstOrNull { it.code == o.diagnosis?.code } ?: diagnoses.firstOrNull()
        val created = syncedAt ?: System.currentTimeMillis()
        val issuer = o.issuer.orProfileOf(by, syncedAt != null)
        // R-42 (F3): the printed order names who asks for it. Annulling issues nothing; a sync copy keeps its issuer.
        if (!annulling && syncedAt == null && issuer.gaps().isNotEmpty()) return@transaction Outcome.ProfileIncomplete
        val stored = o.copy(
            consultationId = consultationId, kind = original?.let { ExamKind.valueOf(it[ExamOrders.kind]) } ?: o.kind,
            items = if (annulling) emptyList() else o.items, indication = if (annulling) "" else o.indication, diagnosis = diagnosis,
            clinicId = clinicId, document = document, authorEmail = by, createdAt = created, replacedById = null, issuer = issuer,
            resultAt = null, resultBy = null, uid = o.uid ?: newUid(),
        )
        val id = ExamOrders.insert {
            it[ExamOrders.uid] = stored.uid!!
            it[ExamOrders.clinicId] = clinicId
            it[ExamOrders.document] = document
            it[ExamOrders.consultationId] = consultationId
            it[authorEmail] = by
            it[createdAt] = created
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
            it[kind] = stored.kind.name
            it[status] = stored.status.name
            it[items] = Json.encodeToString(stored.items)
            it[indication] = stored.indication
            it[diagnosisCode] = diagnosis?.code
            it[diagnosisDescription] = diagnosis?.description
            it[diagnosisKind] = diagnosis?.kind?.name
            it[diagnosisSystem] = diagnosis?.system
            it[diagnosisVersion] = diagnosis?.version
            it[replacesId] = stored.replacesId
            ExamOrders.issuer.write(it, issuer)
        }[ExamOrders.id]
        logAccess(by, clinicId, document, AccessAction.CREATE)
        Outcome.Created(stored.copy(id = id, issuer = issuer, authorName = issuer.name))
    }

    /**
     * Adds the scanned result ([data], Base64) to the order [id] in force, once (R-12), by [by] now (R-11), logged as a
     * CREATE (R-22). [syncedAt]: the original time of a result a desktop sync brings.
     */
    fun attach(clinicIds: List<Long>, document: String, id: Long, data: String, by: String, syncedAt: Long? = null): Attached = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction Attached.NoOrder
        val order = toExamOrders(rowsOf(key.clinicId, key.document)).singleOrNull { it.id == id } ?: return@transaction Attached.NoOrder
        val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull()
        val errors = examResultErrors(bytes)
        if (errors.isNotEmpty() || bytes == null) return@transaction Attached.Invalid(errors)
        if (order.status != ExamOrderStatus.SOLICITADA || order.replacedById != null || order.resultAt != null) return@transaction Attached.Refused
        val now = syncedAt ?: System.currentTimeMillis()
        val stored = Base64.getEncoder().encodeToString(bytes)
        ExamResults.insert {
            it[orderId] = id
            it[ExamResults.data] = stored
            it[uploadedBy] = by
            it[uploadedAt] = now
            if (syncedAt != null) it[receivedAt] = System.currentTimeMillis()
        }
        logAccess(by, key.clinicId, key.document, AccessAction.CREATE)
        Attached.Done(ExamResult(stored, by, now))
    }

    /** The result of order [id] with its type, logged as a READ (R-22); null, and nothing logged, if there is none. */
    fun result(clinicIds: List<Long>, document: String, id: Long, by: String, syncPull: Boolean = false): Pair<ByteArray, ContentType>? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        rowsOf(key.clinicId, key.document).singleOrNull { it[ExamOrders.id] == id } ?: return@transaction null
        val data = ExamResults.selectAll().where { ExamResults.orderId eq id }.singleOrNull()?.get(ExamResults.data) ?: return@transaction null
        logRead(by, key.clinicId, key.document, syncPull)
        val bytes = Base64.getDecoder().decode(data)
        bytes to scanContentType(bytes)
    }

    /**
     * The PDF of order [id] (R-40), logged as a PRINT by [by] in the same transaction (R-22). Null, and nothing logged,
     * if there is no such SOLICITADA order of a live patient among [clinicIds]; an annulled one prints marked as not
     * valid. R-08: the patient is named by [com.luminesway.infinityclinic.patients.PatientSummary.displayLabel].
     */
    fun pdf(clinicIds: List<Long>, document: String, id: Long, by: String, now: Long = System.currentTimeMillis()): ByteArray? = transaction(db) {
        val key = patientKey(clinicIds, document) ?: return@transaction null
        val row = patients.patientRows.selectAll().where { Patients.uid eq key.uid }.single()
        val patient = patients.toPatient(row)
        val rows = rowsOf(patient.clinicId, key.document)
        val all = toExamOrders(rows)
        val o = all.singleOrNull { it.id == id && it.status == ExamOrderStatus.SOLICITADA } ?: return@transaction null
        val clinic = Clinics.selectAll().where { Clinics.id eq patient.clinicId }.single()
        val issuer = o.issuer ?: issuerOf(o.authorEmail)
        logAccess(by, patient.clinicId, key.document, AccessAction.PRINT, now)
        val name = if (o.kind == ExamKind.LAB) "Orden de laboratorio" else "Orden de imagenología"
        confidentialPdf(name, now, branchZone(row)) {
            title(name)
            text("Orden n.º ${o.id} · emitida el ${date(o.createdAt)}")
            o.replacedById?.let { newer -> all.single { it.id == newer } }?.let { text("ANULADA el ${date(it.createdAt)}: no es válida.") }
            establishment(clinic, row)
            heading("Paciente")
            field("Nombre", patient.displayLabel) // R-08: the document for a catastrophic disease
            field(patient.documentType?.let(::documentLabel) ?: "Documento", patient.document)
            field("Historia clínica n.º", patient.document) // R-03: the document is the record number
            heading("Exámenes")
            o.items.forEachIndexed { i, item -> text("${i + 1}. $item") }
            field("Indicación clínica", o.indication)
            o.diagnosis?.let { field("Diagnóstico", "${it.code} ${it.description} (${it.system} ${it.version})") }
            issuerSection(issuer, o.authorEmail)
        }
    }

    private fun rowsOf(clinicId: Long, document: String) = ExamOrders.selectAll()
        .where { (ExamOrders.clinicId eq clinicId) and (ExamOrders.document inList documentsOf(clinicId, document)) }
        .orderBy(ExamOrders.id).toList()
}

/**
 * [rows] of [ExamOrders] with their author's name and result stamp, each knowing which row annuls it (every version
 * must be among [rows]). Runs in the caller's transaction; also used by the exports (R-33, R-41).
 */
internal fun toExamOrders(rows: List<ResultRow>): List<ExamOrder> {
    // R-12: "annulled" is derived from the newer row pointing back, so the original is never touched.
    val replacedBy = rows.mapNotNull { r -> r[ExamOrders.replacesId]?.let { it to r[ExamOrders.id] } }.toMap()
    val results = ExamResults.selectAll().where { ExamResults.orderId inList rows.map { it[ExamOrders.id] } }.associateBy { it[ExamResults.orderId] }
    val names = Users.selectAll().where { Users.email inList rows.map { it[ExamOrders.authorEmail] }.distinct() }
        .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
    return rows.map {
        val id = it[ExamOrders.id]
        ExamOrder(
            consultationId = it[ExamOrders.consultationId],
            kind = ExamKind.valueOf(it[ExamOrders.kind]),
            items = Json.decodeFromString(it[ExamOrders.items]),
            indication = it[ExamOrders.indication],
            diagnosis = it[ExamOrders.diagnosisCode]?.let { code ->
                Diagnosis(
                    code, it[ExamOrders.diagnosisDescription].orEmpty(), DiagnosisKind.valueOf(it[ExamOrders.diagnosisKind]!!),
                    it[ExamOrders.diagnosisSystem]!!, it[ExamOrders.diagnosisVersion]!!,
                )
            },
            status = ExamOrderStatus.valueOf(it[ExamOrders.status]),
            replacesId = it[ExamOrders.replacesId],
            id = id,
            clinicId = it[ExamOrders.clinicId],
            document = it[ExamOrders.document],
            authorEmail = it[ExamOrders.authorEmail],
            authorName = it[ExamOrders.issuer.name] ?: names[it[ExamOrders.authorEmail]],
            createdAt = it[ExamOrders.createdAt],
            replacedById = replacedBy[id],
            issuer = it.issuer(ExamOrders.issuer, it[ExamOrders.authorEmail]),
            resultAt = results[id]?.get(ExamResults.uploadedAt),
            resultBy = results[id]?.get(ExamResults.uploadedBy),
            uid = it[ExamOrders.uid],
        )
    }
}

/**
 * `GET|POST /clinics/{id}/patients/{document}/exam-orders`, `GET …/{orderId}/pdf` and `GET|POST …/{orderId}/result`
 * (F9). Mounted inside [clinical]: everything is 403 outside the health chain (R-21). Ordering and annulling also need
 * [ordersExams] (D-F9-1), and annulling the original's author or the administrator ([mayBeAnnulledBy]); attaching a
 * result needs only clinical access. R-42 (F3): ordering with a profile that has [gaps] is a 400 [PROFILE_INCOMPLETE]. R-12: no update or delete; a second result, or one for an annulled order, is a
 * 409. A clinic the account isn't in, or a patient it doesn't see (deleted included), 404.
 */
fun Route.examOrderRoutes(service: ExamOrderService) {
    route("/exam-orders") {
        get {
            val list = service.list(call.visibleClinics, call.parameters["document"].orEmpty(), call.owner, call.syncPull)
                ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respond(list)
        }
        post {
            val clinic = call.clinic
            if (!clinic.myStaffType.ordersExams) return@post call.respond(HttpStatusCode.Forbidden)
            val sent = call.receive<ExamOrder>().cleaned()
            requireValidUids(sent.uid)
            val errors = sent.validate()
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            val syncedAt = call.syncedCreatedAt(sent.authorEmail)
            val document = call.parameters["document"].orEmpty()
            when (val outcome = retryingUidRace { service.create(call.visibleClinics, document, sent, call.owner, syncedAt, clinic.isAdmin) }) {
                is ExamOrderService.Outcome.Created -> call.respond(HttpStatusCode.Created, outcome.order)
                is ExamOrderService.Outcome.Existing -> call.respond(outcome.order)
                ExamOrderService.Outcome.UidTaken -> call.respond(HttpStatusCode.Conflict, listOf("UID_TAKEN"))
                ExamOrderService.Outcome.NoPatient -> call.respond(HttpStatusCode.NotFound)
                ExamOrderService.Outcome.NoConsultation -> call.respond(HttpStatusCode.NotFound, listOf("CONSULTATION_NOT_FOUND"))
                ExamOrderService.Outcome.NoOriginal -> call.respond(HttpStatusCode.BadRequest, listOf("ORIGINAL_NOT_FOUND"))
                ExamOrderService.Outcome.AlreadyAnnulled -> call.respond(HttpStatusCode.Conflict, listOf("ALREADY_ANNULLED"))
                ExamOrderService.Outcome.NotAllowed -> call.respond(HttpStatusCode.Forbidden)
                ExamOrderService.Outcome.ProfileIncomplete -> call.respond(HttpStatusCode.BadRequest, listOf(PROFILE_INCOMPLETE))
            }
        }
        route("/{orderId}") {
            get("/pdf") {
                val id = call.parameters["orderId"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val pdf = service.pdf(call.visibleClinics, call.parameters["document"].orEmpty(), id, call.owner)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respondPdf(pdf, "examenes")
            }
            get("/result") {
                val id = call.parameters["orderId"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
                val (bytes, type) = service.result(call.visibleClinics, call.parameters["document"].orEmpty(), id, call.owner, call.syncPull)
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respondBytes(bytes, type)
            }
            post("/result") {
                val id = call.parameters["orderId"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
                val sent = call.receive<ExamResult>()
                val syncedAt = call.syncedCreatedAt(sent.uploadedBy)
                when (val outcome = service.attach(call.visibleClinics, call.parameters["document"].orEmpty(), id, sent.data, call.owner, syncedAt)) {
                    is ExamOrderService.Attached.Done -> call.respond(HttpStatusCode.Created, outcome.result.copy(data = ""))
                    ExamOrderService.Attached.NoOrder -> call.respond(HttpStatusCode.NotFound)
                    is ExamOrderService.Attached.Invalid -> call.respond(HttpStatusCode.BadRequest, outcome.errors.map { it.name })
                    ExamOrderService.Attached.Refused -> call.respond(HttpStatusCode.Conflict, listOf("RESULT_REFUSED"))
                }
            }
        }
    }
}
