package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.consultations.*
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.test.*
import kotlin.time.Clock

/** A08 (R-12, R-22): a clinical record sent twice with the same uid (a retry, a double click) is stored once. */
class ClinicalUidTest {
    private class Setup(val clinic: Clinic, val doc: HttpClient) {
        val patient = "/clinics/${clinic.id}/patients/1700000001"
        val consultations = "$patient/consultations"
    }

    private suspend fun ApplicationTestBuilder.setup(): Setup {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        doc.completeProfile()
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        for (d in listOf("1700000001", "1700000002")) {
            doc.postJson("/clinics/${clinic.id}/patients", PatientSummary("Torres", "Ana", d, LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        }
        return Setup(clinic, doc)
    }

    private val flu = Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)

    @Test
    fun retriedConsultationReturnsTheSameRowAndLogsOnce() = testApplication {
        val s = setup()
        val sent = Consultation(reason = "Tos", uid = newUid())
        val first = s.doc.postJson(s.consultations, sent)
        val second = s.doc.postJson(s.consultations, sent)
        assertEquals(HttpStatusCode.Created to HttpStatusCode.OK, first.status to second.status)
        assertEquals(first.body<Consultation>().id, second.body<Consultation>().id)
        assertEquals(sent.uid, second.body<Consultation>().uid)
        assertEquals(1, s.doc.get(s.consultations).body<List<Consultation>>().size)
        val creates = s.doc.get("/clinics/${s.clinic.id}/access-log").body<AccessLog>().entries.count { it.action == AccessAction.CREATE && it.document == "1700000001" }
        assertEquals(2, creates) // the patient and one consultation (R-22)
    }

    @Test
    fun retriedCorrectionIsNotAlreadyReplaced() = testApplication {
        val s = setup()
        val original = s.doc.postJson(s.consultations, Consultation(reason = "Tos")).body<Consultation>()
        val fix = Consultation(reason = "Tos seca", replacesId = original.id, uid = newUid())
        assertEquals(HttpStatusCode.Created, s.doc.postJson(s.consultations, fix).status)
        assertEquals(HttpStatusCode.OK, s.doc.postJson(s.consultations, fix).status)
        assertEquals(2, s.doc.get(s.consultations).body<List<Consultation>>().size)
    }

    @Test
    fun uidOfAnotherPatientOrAuthorIs409AndAMalformedOneIs400() = testApplication {
        val s = setup()
        val sent = Consultation(reason = "Tos", uid = newUid())
        s.doc.postJson(s.consultations, sent)
        assertEquals(HttpStatusCode.Conflict, s.doc.postJson("/clinics/${s.clinic.id}/patients/1700000002/consultations", sent).status)
        val other = signUp("otro@clinica.com")
        val otherClinic = other.postJson("/clinics", Clinic(name = "Sur", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        other.postJson("/clinics/${otherClinic.id}/patients", PatientSummary("Torres", "Ana", "1700000001", LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = otherClinic.branches.single().id))
        assertEquals(HttpStatusCode.Conflict, other.postJson("/clinics/${otherClinic.id}/patients/1700000001/consultations", sent).status)
        assertEquals(HttpStatusCode.BadRequest, s.doc.postJson(s.consultations, sent.copy(uid = "x")).status)
    }

    @Test
    fun prescriptionsCertificatesConsentsAndExamOrdersToo() = testApplication {
        val s = setup()
        val consultation = s.doc.postJson(s.consultations, Consultation(reason = "Tos", diagnoses = listOf(flu))).body<Consultation>()
        val item = PrescriptionItem("Amoxicilina", "Amoxil", "500 mg", "cápsula", "oral", "cápsulas", "1 cápsula", "cada 8 horas", 7, quantityAmount = 21)
        val today = Clock.System.todayIn(TimeZone.of("America/Guayaquil"))
        val records: List<Pair<String, Any>> = listOf(
            "${s.patient}/prescriptions" to Prescription(consultation.id, listOf(item), uid = newUid()),
            "${s.patient}/rest-certificates" to RestCertificate(consultation.id, today, today, flu, uid = newUid()),
            "${s.patient}/consents" to Consent(consultation.id, ConsentStatus.ACEPTADO, consentProcedure(), uid = newUid()),
            "${s.patient}/exam-orders" to ExamOrder(consultation.id, items = listOf("Glucosa"), indication = "Control", uid = newUid()),
        )
        for ((url, record) in records) {
            assertEquals(HttpStatusCode.Created, s.doc.postJson(url, record).status, url)
            assertEquals(HttpStatusCode.OK, s.doc.postJson(url, record).status, url)
            assertEquals(1, s.doc.get(url).body<List<kotlinx.serialization.json.JsonObject>>().size, url)
        }
        val voiding = Prescription(0, status = PrescriptionStatus.ANULADA, replacesId = s.doc.get("${s.patient}/prescriptions").body<List<Prescription>>().single().id, uid = newUid())
        assertEquals(HttpStatusCode.Created, s.doc.postJson("${s.patient}/prescriptions", voiding).status)
        assertEquals(HttpStatusCode.OK, s.doc.postJson("${s.patient}/prescriptions", voiding).status)
    }
}
