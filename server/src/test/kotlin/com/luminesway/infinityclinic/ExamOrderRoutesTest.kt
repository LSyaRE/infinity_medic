package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.ExamKind
import com.luminesway.infinityclinic.consultations.ExamOrder
import com.luminesway.infinityclinic.consultations.ExamOrderStatus
import com.luminesway.infinityclinic.consultations.ExamResult
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import java.util.Base64
import kotlin.test.*

/** F9, R-12, R-21, R-22, R-40: lab and imaging orders, ordered by prescribers, annulled not edited, one result each. */
class ExamOrderRoutesTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
    private fun result(bytes: ByteArray) = ExamResult(Base64.getEncoder().encodeToString(bytes))

    private class Setup(val admin: HttpClient, val clinicId: Long, val url: String, val consultationId: Long, val patient: String)

    /** A clinic whose admin is a doctor with a complete profile, a patient (catastrophic if asked) and a consultation. */
    private suspend fun ApplicationTestBuilder.setUp(catastrophic: Boolean = false, vararg staff: Pair<String, StaffType>): Setup {
        val admin = signUp("admin@clinica.com")
        admin.completeProfile()
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val branch = clinic.branches.single().id
        for ((email, type) in staff) admin.postJson("/clinics/${clinic.id}/members", Member(email, Role.WORKER, branch, staffType = type))
        admin.postJson(
            "/clinics/${clinic.id}/patients",
            PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = branch, catastrophic = catastrophic),
        )
        val patient = "/clinics/${clinic.id}/patients/1700000001"
        val consultation = admin.postJson("$patient/consultations", Consultation(reason = "Control", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)))).body<Consultation>()
        return Setup(admin, clinic.id, "$patient/exam-orders", consultation.id, patient)
    }

    private fun order(consultationId: Long) = ExamOrder(consultationId, ExamKind.LAB, listOf("Biometría hemática", "Glucosa"), "Control anual")
    private fun annulment(o: ExamOrder) = ExamOrder(0, status = ExamOrderStatus.ANULADA, replacesId = o.id)
    private suspend fun HttpClient.log(clinicId: Long) = get("/clinics/$clinicId/access-log").body<AccessLog>().entries.map { it.action }
    private suspend fun HttpClient.pdfText(url: String): String {
        val response = get(url)
        assertEquals(HttpStatusCode.OK, response.status)
        return Loader.loadPDF(response.body<ByteArray>()).use { PDFTextStripper().getText(it) }
    }

    @Test
    fun orderAnnulPrintAndAttachResult() = testApplication {
        application { module(testDatabase()) }
        val s = setUp()
        val created = s.admin.postJson(s.url, order(s.consultationId))
        assertEquals(HttpStatusCode.Created, created.status)
        val o = created.body<ExamOrder>()
        assertEquals(AccessAction.CREATE, s.admin.log(s.clinicId).first())
        val listed = s.admin.get(s.url).body<List<ExamOrder>>().single()
        assertEquals(AccessAction.READ, s.admin.log(s.clinicId).first())
        assertEquals(ExamOrderStatus.SOLICITADA, listed.status)
        assertEquals("Dra. Ana Ruiz", listed.issuer?.name)
        assertEquals("J06.9", listed.diagnosis?.code) // R-13: the consultation's own copy

        val text = s.admin.pdfText("${s.url}/${o.id}/pdf")
        for (expected in listOf("CONFIDENCIAL", "Orden de laboratorio", "Biometría hemática", "Control anual", "1005-2019-123", "J06.9")) {
            assertTrue(expected in text, "$expected not in:\n$text")
        }
        assertEquals(AccessAction.PRINT, s.admin.log(s.clinicId).first())

        assertEquals(HttpStatusCode.Created, s.admin.postJson(s.url, annulment(o)).status)
        assertEquals(HttpStatusCode.Conflict, s.admin.postJson(s.url, annulment(o)).status)
        val kept = s.admin.get(s.url).body<List<ExamOrder>>().single { it.id == o.id }
        assertNotNull(kept.replacedById)
        assertEquals(o.items, kept.items) // R-12: the original stays as it was
        assertTrue("ANULADA" in s.admin.pdfText("${s.url}/${o.id}/pdf"))
        assertEquals(HttpStatusCode.NotFound, s.admin.get("${s.url}/${kept.replacedById}/pdf").status)

        // R-12: no edit or delete.
        assertNotEquals(HttpStatusCode.OK, s.admin.put("${s.url}/${o.id}") { contentType(ContentType.Application.Json); setBody(o) }.status)
        assertNotEquals(HttpStatusCode.OK, s.admin.delete("${s.url}/${o.id}").status)
        // A consultation of no one: 404.
        assertEquals(HttpStatusCode.NotFound, s.admin.postJson(s.url, order(999)).status)
        assertEquals(HttpStatusCode.BadRequest, s.admin.postJson(s.url, order(s.consultationId).copy(indication = " ")).status)
    }

    @Test
    fun receptionGets403OnExamOrders() = testApplication {
        application { module(testDatabase()) }
        val s = setUp(false, "recepcion@clinica.com" to StaffType.RECEPCION)
        val o = s.admin.postJson(s.url, order(s.consultationId)).body<ExamOrder>()
        val reception = signUp("recepcion@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, reception.get(s.url).status)
        assertEquals(HttpStatusCode.Forbidden, reception.postJson(s.url, order(s.consultationId)).status)
        assertEquals(HttpStatusCode.Forbidden, reception.get("${s.url}/${o.id}/pdf").status)
        assertEquals(HttpStatusCode.Forbidden, reception.get("${s.url}/${o.id}/result").status)
        assertEquals(HttpStatusCode.Forbidden, reception.postJson("${s.url}/${o.id}/result", result(png)).status)
    }

    @Test
    fun nurseCannotOrderButCanAttachResult() = testApplication {
        application { module(testDatabase()) }
        val s = setUp(false, "enfermera@clinica.com" to StaffType.ENFERMERIA)
        val o = s.admin.postJson(s.url, order(s.consultationId)).body<ExamOrder>()
        val nurse = signUp("enfermera@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, nurse.postJson(s.url, order(s.consultationId)).status)
        assertEquals(HttpStatusCode.Forbidden, nurse.postJson(s.url, annulment(o)).status)
        assertEquals(HttpStatusCode.Created, nurse.postJson("${s.url}/${o.id}/result", result(png)).status)
        val listed = s.admin.get(s.url).body<List<ExamOrder>>().single()
        assertEquals("enfermera@clinica.com", listed.resultBy)
    }

    @Test
    fun resultIsAttachedOnceAndChecked() = testApplication {
        application { module(testDatabase()) }
        val s = setUp()
        val o = s.admin.postJson(s.url, order(s.consultationId)).body<ExamOrder>()
        val resultUrl = "${s.url}/${o.id}/result"
        assertEquals(HttpStatusCode.NotFound, s.admin.get(resultUrl).status)
        val text = s.admin.postJson(resultUrl, result("hola".toByteArray()))
        assertEquals(HttpStatusCode.BadRequest, text.status)
        assertEquals(listOf("RESULT_INVALID"), text.body<List<String>>())
        val big = s.admin.postJson(resultUrl, result("%PDF-".toByteArray() + ByteArray(5_000_000)))
        assertEquals(listOf("RESULT_TOO_BIG"), big.body<List<String>>())
        assertEquals(HttpStatusCode.Created, s.admin.postJson(resultUrl, result(png)).status)
        assertEquals(HttpStatusCode.Conflict, s.admin.postJson(resultUrl, result(png)).status)
        val back = s.admin.get(resultUrl)
        assertEquals(ContentType.Image.PNG, back.contentType()?.withoutParameters())
        assertContentEquals(png, back.body<ByteArray>())
        assertEquals(AccessAction.READ, s.admin.log(s.clinicId).first()) // the download
    }

    @Test
    fun annulledOrderTakesNoResult() = testApplication {
        application { module(testDatabase()) }
        val s = setUp()
        val o = s.admin.postJson(s.url, order(s.consultationId)).body<ExamOrder>()
        val void = s.admin.postJson(s.url, annulment(o)).body<ExamOrder>()
        assertEquals(HttpStatusCode.Conflict, s.admin.postJson("${s.url}/${o.id}/result", result(png)).status)
        assertEquals(HttpStatusCode.Conflict, s.admin.postJson("${s.url}/${void.id}/result", result(png)).status)
    }

    @Test
    fun deletedPatientHasNoExamOrders() = testApplication {
        application { module(testDatabase()) }
        val s = setUp()
        s.admin.postJson(s.url, order(s.consultationId))
        assertEquals(HttpStatusCode.OK, s.admin.delete(s.patient).status)
        assertEquals(HttpStatusCode.NotFound, s.admin.get(s.url).status)
    }

    @Test
    fun examPdfNamesCatastrophicByDocument() = testApplication {
        application { module(testDatabase()) }
        val s = setUp(catastrophic = true)
        val o = s.admin.postJson(s.url, order(s.consultationId).copy(kind = ExamKind.IMAGING)).body<ExamOrder>()
        val text = s.admin.pdfText("${s.url}/${o.id}/pdf")
        assertTrue("Orden de imagenología" in text)
        assertFalse("Torres" in text)
        assertTrue("1700000001" in text)
    }

    @Test
    fun onlyAuthorOrAdminAnnuls() = testApplication {
        application { module(testDatabase()) }
        val s = setUp(false, "medico@clinica.com" to StaffType.MEDICINA, "medica@clinica.com" to StaffType.MEDICINA)
        val author = signUp("medico@clinica.com")
        val colleague = signUp("medica@clinica.com")
        // R-42 (F3): an order names who asks for it; without a complete profile it's refused.
        assertEquals(listOf("PROFILE_INCOMPLETE"), author.postJson(s.url, order(s.consultationId)).body<List<String>>())
        author.completeProfile(name = "Dr. Pedro Mora")
        colleague.completeProfile(name = "Dra. Eva Paz")
        val o = author.postJson(s.url, order(s.consultationId)).body<ExamOrder>()
        assertEquals(HttpStatusCode.Forbidden, colleague.postJson(s.url, annulment(o)).status)
        assertEquals(HttpStatusCode.Created, s.admin.postJson(s.url, annulment(o)).status)
    }
}
