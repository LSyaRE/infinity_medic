package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.AccessLogTable
import com.luminesway.infinityclinic.AppointmentEvents
import com.luminesway.infinityclinic.Appointments
import com.luminesway.infinityclinic.ScheduleBlocks
import com.luminesway.infinityclinic.Medications
import com.luminesway.infinityclinic.Specialties
import com.luminesway.infinityclinic.WorkingHoursTable
import com.luminesway.infinityclinic.agenda.AppointmentService
import com.luminesway.infinityclinic.agenda.exportedAgenda
import com.luminesway.infinityclinic.agenda.ScheduleService
import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.ClinicExports
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.ConsentAttachments
import com.luminesway.infinityclinic.Consents
import com.luminesway.infinityclinic.ConsultationDiagnoses
import com.luminesway.infinityclinic.consultations.toConsentAttachments
import com.luminesway.infinityclinic.consultations.toConsents
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Members
import com.luminesway.infinityclinic.PatientClinical
import com.luminesway.infinityclinic.PatientClinicalVersions
import com.luminesway.infinityclinic.PatientVersions
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.PatientDocuments
import com.luminesway.infinityclinic.patients.patientKey
import com.luminesway.infinityclinic.RestCertificates
import com.luminesway.infinityclinic.Prescriptions
import com.luminesway.infinityclinic.ExamOrders
import com.luminesway.infinityclinic.ExamResults
import com.luminesway.infinityclinic.consultations.ExamResult
import com.luminesway.infinityclinic.consultations.toExamOrders
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.changesData
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.audit.accessChainOf
import com.luminesway.infinityclinic.audit.accessLogOf
import com.luminesway.infinityclinic.audit.eraseAccessLogOf
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.consultations.toConsultations
import com.luminesway.infinityclinic.consultations.toRestCertificates
import com.luminesway.infinityclinic.consultations.toPrescriptions
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.today
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.andWhere
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * R-33 (Reglamento LOPDP art. 46): when the contract ends, the clinic gets **all** its data, and only then are the
 * copies erased. Who may call this (the administrator) is the route's check. [anchor]: the access log's checkpoints
 * (F6, R-22), exported with the clinic and written afresh after a termination.
 */
class ExportService(private val db: Database, private val anchor: AccessLogAnchor? = null) {

    sealed interface Termination {
        /** [accessLogTail]: the lines after the last export, oldest first, which the ZIP lacks (C37, see [TerminationReceipt]). */
        data class Done(val accessLogTail: List<AccessEntry>) : Termination
        data object NameMismatch : Termination
        /** No export yet, or something changed after the last one: the clinic would lose data. */
        data object NotExported : Termination
        /**
         * A clinic that shares patients wrote records with this clinic's branches; they are its records (R-12) and
         * aren't rewritten, so this clinic can't be erased on its own.
         */
        data object SharedRecords : Termination
    }

    private val patients = PatientService(db)

    /**
     * The ZIP of every record of [clinic] (deleted patients and corrected consultations included), with a LEEME.txt.
     * Logs an EXPORT by [by] (R-22) and stamps [Clinics.exportedAt], in the same transaction.
     */
    fun export(clinic: Clinic, by: String, now: Long = System.currentTimeMillis()): ByteArray = transaction(db) {
        val id = clinic.id
        logAccess(by, id, "", AccessAction.EXPORT, now)
        Clinics.update({ Clinics.id eq id }) { it[exportedAt] = now }
        val row = Clinics.selectAll().where { Clinics.id eq id }.single()
        val patientRows = exportedPatients(id)
        val versions = exportedVersions(id)
        val clinicalVersions = exportedClinicalVersions(id)
        val consultations = exportedConsultations(id)
        zip(
            "LEEME.txt" to README,
            "clinica.json" to json.encodeToString(
                ExportedClinic(clinic.copy(branches = emptyList()), row[Clinics.ownerEmail], row[Clinics.createdAt], now),
            ),
            "sucursales.json" to json.encodeToString(clinic.branches),
            "equipo.json" to json.encodeToString(MemberService(db).list(id)),
            "pacientes.json" to json.encodeToString(patientRows),
            "documentos-pacientes.json" to json.encodeToString(exportedDocuments(id)),
            "versiones-pacientes.json" to json.encodeToString(versions),
            "versiones-clinicas.json" to json.encodeToString(clinicalVersions),
            "consultas.json" to json.encodeToString(consultations),
            "certificados-reposo.json" to json.encodeToString(exportedRestCertificates(id)),
            "recetas.json" to json.encodeToString(exportedPrescriptions(id)),
            "consentimientos.json" to json.encodeToString(exportedConsents(id)),
            "consentimientos-adjuntos.json" to json.encodeToString(exportedConsentAttachments(id)),
            "examenes.json" to json.encodeToString(exportedExamOrders(id)),
            "examenes-resultados.json" to json.encodeToString(exportedExamResults(id)),
            "citas.json" to json.encodeToString(AppointmentService(db).exported(id)), // F8, R-33
            "horarios.json" to json.encodeToString(exportedAgenda(id, ScheduleService(db))),
            "bitacora.json" to json.encodeToString(accessLogOf(db, id, anchor)), // every line: no limit (F6)
            "bitacora-cadena.json" to json.encodeToString(accessChainOf(id)), // R-33, R-22 (A03): verifiable on its own
            // F6: the clinic's signed checkpoints. Its key isn't in the ZIP: with it, whoever holds the ZIP could redo
            // the chain while the clinic is active; the operator hands it to an expert or to the terminated clinic.
            "bitacora-anclas.json" to json.encodeToString(anchor?.all(id).orEmpty()),
        )
    }

    /**
     * Erases [clinic] and everything in it, physically: the only purge of clinical records there is, asked for by the
     * clinic itself after receiving its data (R-33). Needs [typedName] to be its name and an export at or after its
     * last change. Its access-log chain goes too (C20, R-22 vs R-33: it is in the export), without touching the other
     * clinics' chains (A03, see [eraseAccessLogOf]); the DELETE line logged last is all that stays of it. Its chain
     * then starts again at that line, so a fresh checkpoint verified from the start is written (F6).
     */
    fun terminate(clinic: Clinic, typedName: String, by: String): Termination = terminateInDb(clinic, typedName, by)
        .also { if (it is Termination.Done) anchor?.write(db, clinic.id, fromStart = true) }

    private fun terminateInDb(clinic: Clinic, typedName: String, by: String): Termination = transaction(db) {
        val id = clinic.id
        if (typedName.trim() != clinic.name) return@transaction Termination.NameMismatch
        val exportedAt = Clinics.selectAll().where { Clinics.id eq id }.single()[Clinics.exportedAt]
        if (exportedAt == null || exportedAt < lastChange(id)) return@transaction Termination.NotExported
        val branchIds = Branches.selectAll().where { Branches.clinicId eq id }.map { it[Branches.id] }
        if (!Consultations.selectAll().where { (Consultations.branchId inList branchIds) and (Consultations.clinicId neq id) }.empty()) {
            return@transaction Termination.SharedRecords
        }
        // C37, C20: what the ZIP lacks is what came after its clinic-wide EXPORT line (written in the export's own
        // transaction, so the ZIP's log ends there); by line, not by time, so a read in the same millisecond isn't lost.
        val tail = accessLogOf(db, id).entries.takeWhile { !(it.action == AccessAction.EXPORT && it.document.isEmpty()) }.reversed()
        eraseClinic(id)
        logAccess(by, id, "", AccessAction.DELETE)
        Termination.Done(tail)
    }

    /**
     * The newest change to the clinic's data: every patient and consultation write and every team change is in the
     * access log (R-22; team members' own dates cover additions and removals from before that), and editing the
     * clinic or its branches clears [Clinics.exportedAt] instead. Only lines that changed data count ([changesData],
     * C37); the reads after the export reach the clinic in [Termination.Done.accessLogTail], so the whole log is still
     * delivered before it is erased (C20, R-22).
     */
    private fun lastChange(id: Long): Long {
        val writes = AccessAction.entries.filter { it.changesData }.map { it.name }
        val logged = AccessLogTable.selectAll().where { (AccessLogTable.clinicId eq id) and (AccessLogTable.action inList writes) }
            .map { it[AccessLogTable.at] }
        val team = Members.selectAll().where { Members.clinicId eq id }.flatMap { listOfNotNull(it[Members.createdAt], it[Members.deletedAt]) }
        val branches = Branches.selectAll().where { Branches.clinicId eq id }.map { it[Branches.createdAt] }
        return (logged + team + branches).maxOrNull() ?: 0
    }

    /**
     * R-41: one patient's data, from the clinic among [clinicIds] (the ones the caller sees) that holds it, deleted or
     * not; null, and nothing logged, if none does. Logs an EXPORT by [by] for that patient (R-22), in the same transaction.
     */
    fun exportPatient(clinicIds: List<Long>, document: String, by: String, now: Long = System.currentTimeMillis()): ExportedPatientRecord? =
        transaction(db) {
            // A16: by its current or an earlier document; the records of every document it had.
            val key = patientKey(clinicIds, document, deleted = null) ?: return@transaction null
            val id = key.clinicId
            val documents = key.documents
            logAccess(by, id, key.document, AccessAction.EXPORT, now)
            ExportedPatientRecord(
                exportedPatients(id, listOf(key.document)).single(), exportedVersions(id, documents),
                exportedClinicalVersions(id, documents), exportedConsultations(id, documents), now,
                exportedRestCertificates(id, documents),
                exportedPrescriptions(id, documents),
                exportedConsents(id, documents),
                exportedConsentAttachments(id, documents),
                documents = exportedDocuments(id, documents),
                examOrders = exportedExamOrders(id, documents),
                examResults = exportedExamResults(id, documents),
            )
        }

    // The entries of both exports: the whole clinic, or only [document]'s when given. They run in the caller's transaction.

    private fun exportedPatients(clinicId: Long, documents: List<String>? = null) = patients.patientRows.selectAll()
        .where { Patients.clinicId eq clinicId }.apply { documents?.let { d -> andWhere { Patients.document inList d } } }
        .orderBy(Patients.createdAt, SortOrder.ASC)
        .map { ExportedPatient(patients.toPatient(it), it[Patients.version], it[Patients.createdAt], it[Patients.deletedAt]) }

    /** A16 (R-02): documentos-pacientes.json, every document each patient has had, with its uid. */
    private fun exportedDocuments(clinicId: Long, documents: List<String>? = null) = PatientDocuments.selectAll()
        .where { PatientDocuments.clinicId eq clinicId }.apply { documents?.let { d -> andWhere { PatientDocuments.document inList d } } }
        .orderBy(PatientDocuments.since to SortOrder.ASC, PatientDocuments.document to SortOrder.ASC)
        .map {
            ExportedPatientDocument(
                it[PatientDocuments.patientUid], it[PatientDocuments.document], it[PatientDocuments.documentType],
                it[PatientDocuments.since], it[PatientDocuments.by],
            )
        }

    private fun exportedVersions(clinicId: Long, documents: List<String>? = null) = PatientVersions.selectAll()
        .where { PatientVersions.clinicId eq clinicId }.apply { documents?.let { d -> andWhere { PatientVersions.document inList d } } }
        .orderBy(PatientVersions.document to SortOrder.ASC, PatientVersions.version to SortOrder.ASC)
        .map {
            ExportedPatientVersion(
                it[PatientVersions.document], it[PatientVersions.version], it[PatientVersions.replacedBy],
                it[PatientVersions.replacedAt], json.parseToJsonElement(it[PatientVersions.data]),
            )
        }

    private fun exportedClinicalVersions(clinicId: Long, documents: List<String>? = null) = PatientClinicalVersions.selectAll()
        .where { PatientClinicalVersions.clinicId eq clinicId }
        .apply { documents?.let { d -> andWhere { PatientClinicalVersions.document inList d } } }
        .orderBy(PatientClinicalVersions.document to SortOrder.ASC, PatientClinicalVersions.version to SortOrder.ASC)
        .map {
            ExportedClinicalVersion(
                it[PatientClinicalVersions.document], it[PatientClinicalVersions.version],
                it[PatientClinicalVersions.bloodType], it[PatientClinicalVersions.allergies],
                it[PatientClinicalVersions.conditions], it[PatientClinicalVersions.medications],
                it[PatientClinicalVersions.replacedBy], it[PatientClinicalVersions.replacedAt],
                it[PatientClinicalVersions.catastrophic], it[PatientClinicalVersions.noKnownAllergies],
            )
        }

    private fun exportedConsultations(clinicId: Long, documents: List<String>? = null) = toConsultations(
        Consultations.selectAll().where { Consultations.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { Consultations.document inList d } } }
            .orderBy(Consultations.id, SortOrder.ASC).toList(),
    )

    private fun exportedRestCertificates(clinicId: Long, documents: List<String>? = null) = toRestCertificates(
        RestCertificates.selectAll().where { RestCertificates.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { RestCertificates.document inList d } } }
            .orderBy(RestCertificates.id, SortOrder.ASC).toList(),
    )

    private fun exportedPrescriptions(clinicId: Long, documents: List<String>? = null) = toPrescriptions(
        Prescriptions.selectAll().where { Prescriptions.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { Prescriptions.document inList d } } }
            .orderBy(Prescriptions.id, SortOrder.ASC).toList(),
    )

    private fun exportedConsents(clinicId: Long, documents: List<String>? = null) = toConsents(
        Consents.selectAll().where { Consents.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { Consents.document inList d } } }
            .orderBy(Consents.id, SortOrder.ASC).toList(),
    )

    private fun exportedExamOrders(clinicId: Long, documents: List<String>? = null) = toExamOrders(
        ExamOrders.selectAll().where { ExamOrders.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { ExamOrders.document inList d } } }
            .orderBy(ExamOrders.id, SortOrder.ASC).toList(),
    )

    private fun exportedExamResults(clinicId: Long, documents: List<String>? = null) =
        (ExamResults innerJoin ExamOrders).selectAll().where { ExamOrders.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { ExamOrders.document inList d } } }
            .orderBy(ExamResults.orderId, SortOrder.ASC)
            .map { ExportedExamResult(it[ExamResults.orderId], ExamResult(it[ExamResults.data], it[ExamResults.uploadedBy], it[ExamResults.uploadedAt])) }

    private fun exportedConsentAttachments(clinicId: Long, documents: List<String>? = null) = toConsentAttachments(
        (ConsentAttachments innerJoin Consents).selectAll().where { Consents.clinicId eq clinicId }
            .apply { documents?.let { d -> andWhere { Consents.document inList d } } }
            .orderBy(ConsentAttachments.consentId, SortOrder.ASC).toList(),
    )

    private fun zip(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private companion object {
        val json = Json { prettyPrint = true; encodeDefaults = true }

        val README = """
            Exportación completa de la clínica (Infinity Clinic)
            ====================================================

            Todos los datos de la clínica al momento de exportar (Reglamento a la LOPDP, art. 46).
            Texto en UTF-8; cada archivo .json es JSON estándar. Fechas y horas como milisegundos desde
            1970-01-01 UTC; fechas de calendario como AAAA-MM-DD.

            clinica.json              La clínica: datos de identificación y contacto, correo del administrador
                                      (adminEmail), fecha de creación (createdAt) y de esta exportación (exportedAt).
            sucursales.json           Sucursales: dirección, tipología, código RUES y vencimiento del permiso ACESS.
            equipo.json               Personas del equipo: correo, rol, sucursal y tipo de personal.
            pacientes.json            Todos los pacientes, también los eliminados (deletedAt no nulo). "patient" es la
                                      versión vigente, con sus datos clínicos (grupo sanguíneo, alergias,
                                      antecedentes, medicación y si tiene una enfermedad catastrófica o rara,
                                      "catastrophic"), y "version" el número de su identificación.
            documentos-pacientes.json Cada documento que ha tenido cada paciente (uno corregido sigue aquí), con el
                                      identificador del paciente (patientUid, el "uid" de pacientes.json), desde
                                      cuándo (since) y quién lo registró (by). Los registros clínicos conservan el
                                      documento con que se escribieron.
            versiones-pacientes.json  Versiones anteriores de la identificación de cada paciente ("data"), con quién
                                      las reemplazó (replacedBy) y cuándo (replacedAt).
            versiones-clinicas.json   Versiones anteriores de los datos clínicos de cada paciente (bloodType,
                                      allergies, noKnownAllergies, conditions, medications, catastrophic), con quién
                                      las reemplazó y cuándo.
            consultas.json            Consultas con sus diagnósticos CIE-10. Una corrección es otra consulta cuyo
                                      replacesId apunta a la que corrige; la original sigue aquí y su replacedById
                                      apunta a la corrección.
            certificados-reposo.json  Certificados de reposo emitidos, con su consulta (consultationId) y diagnóstico
                                      CIE-10. Anular uno es emitir otro cuyo replacesId apunta al anulado, que sigue
                                      aquí con replacedById.
            recetas.json              Recetas de cada consulta (consultationId), con sus medicamentos (items). Una
                                      anulación (status ANULADA) o una receta que reemplaza a otra apunta a ella con
                                      replacesId; la original sigue aquí y su replacedById apunta a esa.
            consentimientos.json      Consentimientos informados (formulario 024) de cada consulta (consultationId):
                                      ACEPTADO o NEGADO con el procedimiento (procedure), y REVOCADO con replacesId
                                      apuntando al aceptado que revoca, cuyo replacedById apunta a la revocatoria.
            consentimientos-adjuntos.json  Escaneo firmado de cada consentimiento (consentId): PNG, JPEG o PDF en
                                      Base64 (data), con quién lo subió (uploadedBy) y cuándo (uploadedAt).
            examenes.json             Órdenes de laboratorio (LAB, formulario 010) e imagen (IMAGING, formulario 012)
                                      de cada consulta (consultationId), con los exámenes (items), la indicación
                                      clínica y el diagnóstico CIE-10. Una anulación (status ANULADA) apunta a la orden
                                      con replacesId; la original sigue aquí y su replacedById apunta a la anulación.
            examenes-resultados.json  Resultado escaneado de cada orden (orderId): PNG, JPEG o PDF en Base64
                                      (result.data), con quién lo subió (uploadedBy) y cuándo (uploadedAt).
            citas.json                Citas (dato administrativo, no clínico): paciente (document), profesional
                                      (professionalEmail), sucursal, inicio y fin en hora local de la sucursal
                                      (AAAA-MM-DDTHH:MM), estado, nota para recepción y motivo de cancelación; en
                                      "events", cada cambio de estado u hora con quién (by) y cuándo (at).
            horarios.json             Especialidades de la clínica (las eliminadas con deletedAt) y el horario
                                      semanal y los bloqueos de cada profesional.
            bitacora.json             Bitácora de accesos: quién abrió o cambió qué historia y cuándo. "intact" indica
                                      si la cadena de verificación estaba íntegra al exportar. En los cambios del
                                      equipo, member es la persona y change lo que se le dio: rol (role), sucursal
                                      (branch) y tipo de personal (staffType), con el valor anterior en old… al editar.
            bitacora-cadena.json      La misma bitácora, de la más antigua a la más reciente, con su cadena para
                                      comprobarla sin el sistema: cada línea (entry) lleva prevHash, el hash de la
                                      anterior (vacío en la primera), y hash, el SHA-256 en hexadecimal de prevHash,
                                      at, email, clinicId, document y action (y member y los campos de change, si los
                                      hay) unidos con el carácter U+0000. En las líneas version 2 el hash es el
                                      SHA-256 de ese texto y se puede recalcular. En las version 3 es un HMAC-SHA256
                                      del mismo texto con una clave del servidor propia de esta clínica: sin ella se
                                      comprueba que cada prevHash sea el hash de la anterior (desde vacío), no el
                                      contenido; el contenido lo verificó el servidor al exportar ("intact" de
                                      bitacora.json). La clave de la clínica la puede pedir un perito, o la clínica una
                                      vez terminada, al operador del servicio.
            bitacora-anclas.json      Puntos de control de esa cadena guardados fuera de la base de datos: la última
                                      línea (lastId, hash) en cada momento (at), si la cadena estaba íntegra (intact) y
                                      su firma (mac, HMAC-SHA256 con la misma clave de la clínica).
        """.trimIndent() + "\n"
    }
}

/**
 * R-33: physically erases clinic [id] and every copy the server keeps of it: its records, team, branches, the export
 * kept by the account purge and its access-log chain (see [eraseAccessLogOf]). Runs in the
 * caller's transaction, which logs the termination right after. [ExportService.terminate] calls it, and so does a
 * restore of a backup older than the termination (C28), so the backup doesn't bring the clinic back.
 */
internal fun eraseClinic(id: Long) {
    // R-44: certificates hang from consultations; annulments first, as they point at what they annul.
    val certificateIds = RestCertificates.selectAll().where { RestCertificates.clinicId eq id }.map { it[RestCertificates.id] }
    for (cid in certificateIds.sortedDescending()) RestCertificates.deleteWhere { RestCertificates.id eq cid }
    // Prescriptions point at consultations and at each other: newest first, before the consultations.
    val prescriptionIds = Prescriptions.selectAll().where { Prescriptions.clinicId eq id }.map { it[Prescriptions.id] }
    for (pid in prescriptionIds.sortedDescending()) Prescriptions.deleteWhere { Prescriptions.id eq pid }
    // F9: exam orders too; results first, then annulments before what they annul.
    val examIds = ExamOrders.selectAll().where { ExamOrders.clinicId eq id }.map { it[ExamOrders.id] }
    ExamResults.deleteWhere { ExamResults.orderId inList examIds }
    for (eid in examIds.sortedDescending()) ExamOrders.deleteWhere { ExamOrders.id eq eid }
    // R-15: consents too; scans first, then revocations before what they revoke.
    val consentIds = Consents.selectAll().where { Consents.clinicId eq id }.map { it[Consents.id] }
    ConsentAttachments.deleteWhere { ConsentAttachments.consentId inList consentIds }
    for (cid in consentIds.sortedDescending()) Consents.deleteWhere { Consents.id eq cid }
    val consultationIds = Consultations.selectAll().where { Consultations.clinicId eq id }.map { it[Consultations.id] }
    ConsultationDiagnoses.deleteWhere { ConsultationDiagnoses.consultationId inList consultationIds }
    // Newest first: a correction always comes after what it corrects and still points at it.
    for (cid in consultationIds.sortedDescending()) Consultations.deleteWhere { Consultations.id eq cid }
    PatientVersions.deleteWhere { PatientVersions.clinicId eq id }
    // R-14: clinical data lives apart from Patients (same key, no foreign key); versions first, then the live rows.
    PatientClinicalVersions.deleteWhere { PatientClinicalVersions.clinicId eq id }
    PatientClinical.deleteWhere { PatientClinical.clinicId eq id }
    Patients.deleteWhere { Patients.clinicId eq id }
    PatientDocuments.deleteWhere { PatientDocuments.clinicId eq id } // A16
    Members.deleteWhere { Members.clinicId eq id }
    // F8: the agenda points at branches; the trail first, as it points at the appointments.
    val appointmentIds = Appointments.selectAll().where { Appointments.clinicId eq id }.map { it[Appointments.id] }
    AppointmentEvents.deleteWhere { AppointmentEvents.appointmentId inList appointmentIds }
    Appointments.deleteWhere { Appointments.clinicId eq id }
    ScheduleBlocks.deleteWhere { ScheduleBlocks.clinicId eq id }
    WorkingHoursTable.deleteWhere { WorkingHoursTable.clinicId eq id }
    Specialties.deleteWhere { Specialties.clinicId eq id }
    Medications.deleteWhere { Medications.clinicId eq id }
    // A sharing clinic's consultation with one of these branches would fail the foreign key here: terminate checks
    // first and answers SharedRecords. ponytail: a restore (C28) doesn't check, so the whole transaction rolls back
    // and the database stays as it was; give it the same check if that ever happens with real clinics.
    Branches.deleteWhere { Branches.clinicId eq id }
    Clinics.deleteWhere { Clinics.id eq id }
    ClinicExports.deleteWhere { ClinicExports.clinicId eq id } // R-33: the copy kept by the account purge, if any
    eraseAccessLogOf(id)
}

/**
 * `GET /clinics/{id}/export` and `POST /clinics/{id}/terminate`, for the clinic's administrator only (R-33); anyone
 * else gets 404, as for the access log. Terminating answers 400 for a wrong name, 409 `NOT_EXPORTED` without a fresh export
 * and 409 `SHARED_RECORDS` when a clinic that shares patients wrote records with its branches.
 * Mounted inside [clinicScope].
 */
fun Route.exportRoutes(service: ExportService) {
    get("/export") {
        val clinic = call.clinic.takeIf { it.isAdmin } ?: return@get call.respond(HttpStatusCode.NotFound)
        val zip = service.export(clinic, call.owner)
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, exportFileName(today())).toString(),
        )
        call.respondBytes(zip, ContentType.Application.Zip)
    }
    post("/terminate") {
        val clinic = call.clinic.takeIf { it.isAdmin } ?: return@post call.respond(HttpStatusCode.NotFound)
        when (val result = service.terminate(clinic, call.receive<TerminateRequest>().clinicName, call.owner)) {
            is ExportService.Termination.Done -> call.respond(TerminationReceipt(clinic.answered(), result.accessLogTail))
            ExportService.Termination.NameMismatch -> call.respond(HttpStatusCode.BadRequest, listOf("NAME_MISMATCH"))
            ExportService.Termination.NotExported -> call.respond(HttpStatusCode.Conflict, listOf("NOT_EXPORTED"))
            ExportService.Termination.SharedRecords -> call.respond(HttpStatusCode.Conflict, listOf("SHARED_RECORDS"))
        }
    }
}

/**
 * `GET …/patients/{document}/export`: one patient's data as JSON (R-41), mounted inside [clinical] (R-21: it carries
 * clinical data), any role. A patient of another sharing clinic is exported too, as the record itself is visible here.
 */
fun Route.patientExportRoute(service: ExportService) {
    get("/export") {
        val record = service.exportPatient(call.visibleClinics, call.parameters["document"].orEmpty(), call.owner)
            ?: return@get call.respond(HttpStatusCode.NotFound)
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, confidentialFileName("paciente", "json")).toString(),
        )
        call.respond(record)
    }
}
