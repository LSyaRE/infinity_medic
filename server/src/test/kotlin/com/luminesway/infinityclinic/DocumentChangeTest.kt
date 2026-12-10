package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportedPatientRecord
import com.luminesway.infinityclinic.consultations.*
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.PatientVersion
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.serialization.json.Json
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*
import kotlin.time.Clock

/**
 * A16 (R-02, R-03, R-12, R-22): a patient registered with a temporary code (C34) gets their cédula; the clinical
 * records keep the code they were written with and are found by either number; nothing clinical is rewritten.
 */
class DocumentChangeTest {
    private val temporary = "76543210987654321"
    private val cedula = "1710034065"
    private val flu = Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)

    @Test
    fun aTemporaryCodeBecomesTheCedulaAndTheHistoryFollows() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        doc.completeProfile()
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val patients = "/clinics/${clinic.id}/patients"
        val ana = PatientSummary("Torres", "Ana", temporary, LocalDate(1990, 1, 1), sex = Sex.FEMALE, documentType = DocumentType.SIN_DOCUMENTO, branchId = clinic.branches.single().id)
        assertEquals(HttpStatusCode.Created, doc.postJson(patients, ana).status)
        val consultation = doc.postJson("$patients/$temporary/consultations", Consultation(reason = "Tos", diagnoses = listOf(flu))).body<Consultation>()
        val item = PrescriptionItem("Amoxicilina", "Amoxil", "500 mg", "cápsula", "oral", "cápsulas", "1 cápsula", "cada 8 horas", 7, quantityAmount = 21)
        doc.postJson("$patients/$temporary/prescriptions", Prescription(consultation.id, listOf(item)))
        val today = Clock.System.todayIn(TimeZone.of("America/Guayaquil"))
        doc.postJson("$patients/$temporary/rest-certificates", RestCertificate(consultation.id, today, today, flu))
        doc.postJson("$patients/$temporary/consents", Consent(consultation.id, ConsentStatus.ACEPTADO, consentProcedure()))
        val immutable = listOf(Consultations, Prescriptions, RestCertificates, Consents, ConsultationDiagnoses)
        fun snapshot() = transaction(db) { immutable.map { t -> t.selectAll().map { r -> t.columns.map { r[it] } } } }
        val before = snapshot()
        suspend fun records(document: String) = listOf("consultations", "prescriptions", "rest-certificates", "consents")
            .map { doc.get("$patients/$document/$it").bodyAsText() }

        val listedBefore = records(temporary)
        val changed = doc.putJson("$patients/$temporary", ana.copy(document = cedula, documentType = DocumentType.CEDULA))
        assertEquals(HttpStatusCode.OK, changed.status)
        assertEquals(cedula, changed.body<PatientSummary>().document)

        assertEquals(before, snapshot()) // R-12: no clinical row touched
        val listedAfter = records(cedula)
        assertEquals(listedBefore, listedAfter)
        assertEquals(listedBefore, records(temporary)) // paper with the old number still finds them
        assertEquals(cedula, doc.get("$patients/$temporary").body<PatientSummary>().document)
        assertEquals(listOf(cedula), doc.get(patients).body<List<PatientSummary>>().map { it.document })
        assertTrue(doc.get("$patients/$cedula/versions").body<List<PatientVersion>>().any { it.data.document == temporary })

        val log = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertTrue(log.entries.any { it.action == AccessAction.UPDATE && it.document == cedula })
        assertTrue(log.entries.any { it.action == AccessAction.DOCUMENT_CHANGED && it.document == temporary && it.currentDocument == cedula })
        assertTrue(log.entries.filter { it.document == cedula }.all { it.currentDocument == null })

        // R-41, R-40: the export and the history PDF carry the earlier number too.
        val record = Json { ignoreUnknownKeys = true }.decodeFromString<ExportedPatientRecord>(doc.get("$patients/$cedula/export").bodyAsText())
        assertEquals(listOf(temporary, cedula), record.documents.map { it.document })
        assertEquals(1, record.consultations.size)
        Loader.loadPDF(doc.get("$patients/$cedula/pdf").body<ByteArray>()).use { pdf ->
            assertTrue(temporary in PDFTextStripper().getText(pdf).replace(Regex("\\s"), ""))
        }
    }

    @Test
    fun aTakenDocumentIsRefusedAndACedulaNeverGoesBackToATemporaryCode() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        val patients = "/clinics/${clinic.id}/patients"
        val ana = PatientSummary("Torres", "Ana", temporary, LocalDate(1990, 1, 1), sex = Sex.FEMALE, documentType = DocumentType.SIN_DOCUMENTO, branchId = clinic.branches.single().id)
        val luis = PatientSummary("Pérez", "Luis", "1700000001", LocalDate(1990, 1, 1), sex = Sex.MALE, documentType = DocumentType.CEDULA, branchId = clinic.branches.single().id)
        doc.postJson(patients, ana)
        doc.postJson(patients, luis)
        // Luis's document, or a code Ana had, is taken for good (R-03).
        assertEquals(HttpStatusCode.Conflict, doc.putJson("$patients/$temporary", ana.copy(document = "1700000001", documentType = DocumentType.CEDULA)).status)
        assertEquals(HttpStatusCode.OK, doc.putJson("$patients/$temporary", ana.copy(document = cedula, documentType = DocumentType.CEDULA)).status)
        assertEquals(HttpStatusCode.Conflict, doc.postJson(patients, luis.copy(document = temporary, documentType = DocumentType.SIN_DOCUMENTO)).status)
        // Back to a temporary code: never.
        val back = doc.putJson("$patients/$cedula", ana.copy(document = "12345678901234567", documentType = DocumentType.SIN_DOCUMENTO))
        assertEquals(HttpStatusCode.BadRequest, back.status)
        assertEquals(listOf("DOCUMENT_CHANGE_TO_TEMPORARY"), back.body<List<String>>())
    }
}
