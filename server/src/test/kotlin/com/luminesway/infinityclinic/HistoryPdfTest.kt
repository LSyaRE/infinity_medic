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
import com.luminesway.infinityclinic.consultations.SYNC_CREATED_AT_HEADER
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
import kotlin.test.*

/** R-40: the history PDF says «CONFIDENCIAL» on every page and nothing identifying in its file name or title. */
class HistoryPdfTest {

    @Test
    fun confidentialOnEveryPageAndAnonymousFileName() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        admin.post("/clinics/${clinic.id}/members") {
            contentType(ContentType.Application.Json)
            setBody(Member("recepcion@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.RECEPCION))
        }
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id, allergies = "Penicilina")
        admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        val url = "/clinics/${clinic.id}/patients/1700000001"
        // Enough consultations for several pages, plus one correction (R-12).
        val first = admin.post("$url/consultations") {
            contentType(ContentType.Application.Json)
            setBody(Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.PRESUNTIVO))))
        }.body<Consultation>()
        admin.post("$url/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Tos seca", replacesId = first.id)) }
        repeat(30) { i ->
            admin.post("$url/consultations") {
                contentType(ContentType.Application.Json)
                setBody(Consultation(reason = "Control $i", plan = "Reposo, hidratación y volver en una semana. ".repeat(4)))
            }
        }

        // R-21: reception doesn't see clinical data, so no history either.
        assertEquals(HttpStatusCode.Forbidden, signUp("recepcion@clinica.com").get("$url/pdf").status)
        assertEquals(HttpStatusCode.NotFound, admin.get("/clinics/${clinic.id}/patients/0000000000/pdf").status)

        val response = admin.get("$url/pdf")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Application.Pdf, response.contentType()?.withoutParameters())
        val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
        assertTrue(Regex("""historia-[0-9a-z]+\.pdf""").containsMatchIn(disposition), disposition)
        for (identifying in listOf("Torres", "Ana", "1700000001")) assertFalse(identifying in disposition, disposition)

        Loader.loadPDF(response.body<ByteArray>()).use { pdf ->
            assertTrue(pdf.numberOfPages > 1, "pages: ${pdf.numberOfPages}")
            for (identifying in listOf("Torres", "Ana", "1700000001")) {
                assertFalse(identifying in pdf.documentInformation.title.orEmpty())
                assertFalse(identifying in pdf.documentInformation.subject.orEmpty())
            }
            for (page in 1..pdf.numberOfPages) {
                val text = PDFTextStripper().apply { startPage = page; endPage = page }.getText(pdf)
                assertTrue("CONFIDENCIAL" in text, "page $page")
                assertTrue("Página $page de ${pdf.numberOfPages}" in text, "page $page")
            }
            val all = PDFTextStripper().getText(pdf)
            assertTrue("Torres" in all && "Penicilina" in all && "J06.9" in all)
            assertTrue("CORREGIDA: la versión vigente es la consulta n.º" in all)
        }

        // R-22: logged as PRINT, by whom.
        val printed = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(AccessAction.PRINT, printed.action)
        assertEquals("admin@clinica.com", printed.email)
        assertEquals("1700000001", printed.document)
    }

    @Test
    fun aPastVisitWithoutTimePrintsItsDayOnly() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        doc.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        val url = "/clinics/${clinic.id}/patients/1700000001"
        suspend fun create(c: Consultation) = doc.post("$url/consultations") { contentType(ContentType.Application.Json); setBody(c) }.body<Consultation>()
        // R-11 (C26): 2026-03-10 given without a time (its start in Ecuador), and 2026-03-11 at 09:30.
        val dayOnly = create(Consultation(reason = "Tos", attendedAt = 1_773_118_800_000, attendedDayOnly = true))
        val timed = create(Consultation(reason = "Fiebre", attendedAt = 1_773_239_400_000))
        assertTrue(dayOnly.attendedDayOnly)
        assertFalse(timed.attendedDayOnly)
        // A correction sent without a visit time is the same visit: still day only.
        val fix = create(Consultation(reason = "Tos seca", replacesId = dayOnly.id))
        assertTrue(doc.get("$url/consultations").body<List<Consultation>>().single { it.id == fix.id }.attendedDayOnly)

        val all = Loader.loadPDF(doc.get("$url/pdf").body<ByteArray>()).use { PDFTextStripper().getText(it) }
        assertTrue("Consulta n.º ${dayOnly.id} · 10/03/2026\n" in all.replace("\r", ""), all)
        assertFalse("10/03/2026 00:00" in all, all)
        assertTrue("Consulta n.º ${timed.id} · 11/03/2026 09:30" in all, all)
    }

    /**
     * A05, R-11 (F1 T6): whoever may create a record may back-date their own through sync; it can't be refused without
     * breaking real copies, so the history shows it. Only a copy that arrived over a day after its time carries the note.
     */
    @Test
    fun aConsultationSyncedOverADayLateSaysWhenItArrived() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        doc.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        val url = "/clinics/${clinic.id}/patients/1700000001"
        val threeDaysAgo = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        doc.post("$url/consultations") {
            contentType(ContentType.Application.Json)
            header(SYNC_CREATED_AT_HEADER, threeDaysAgo.toString())
            setBody(Consultation(reason = "Tos", authorEmail = "doc@clinica.com"))
        }
        doc.post("$url/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Control")) }

        val text = Loader.loadPDF(doc.get("$url/pdf").body<ByteArray>()).use { PDFTextStripper().getText(it) }
        assertEquals(1, Regex("sincronizada el").findAll(text).count(), text)
    }
}
