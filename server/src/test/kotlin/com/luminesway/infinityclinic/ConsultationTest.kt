package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.*

/** R-10 to R-13, R-26: consultations are created and corrected, never edited or deleted. */
class ConsultationTest {
    private suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient {
        val client = createClient { install(ContentNegotiation) { json() } }
        val token = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, "secreto123"))
        }.body<AuthResponse>().token
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest { bearerAuth(token) }
        }
    }

    private suspend fun HttpClient.post(url: String, c: Consultation) =
        post(url) { contentType(ContentType.Application.Json); setBody(c) }

    @Test
    fun createListAndCorrectWithoutLosingTheOriginal() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE))
        }
        val url = "/clinics/${clinic.id}/patients/1700000001/consultations"
        val before = System.currentTimeMillis()

        // R-11: the author is the token's account and the date the server's, whatever the body says.
        val first = doc.post(url, Consultation(
            reason = "Tos", diagnoses = listOf(Diagnosis("j069", "", DiagnosisKind.PRESUNTIVO)),
            authorEmail = "otro@clinica.com", createdAt = 1,
        ))
        assertEquals(HttpStatusCode.Created, first.status)
        val original = first.body<Consultation>()
        assertEquals("doc@clinica.com", original.authorEmail)
        assertTrue(original.createdAt >= before)
        assertEquals(original.createdAt, original.attendedAt)
        assertEquals(Diagnosis("J06.9", original.diagnoses.single().description, DiagnosisKind.PRESUNTIVO, "CIE-10", "2018"), original.diagnoses.single())

        // R-26: a paper record typed in later keeps its real date and sorts by it.
        val paper = doc.post(url, Consultation(reason = "Fiebre", attendedAt = before - 86_400_000, transcribedFromPaper = true)).body<Consultation>()
        assertTrue(paper.createdAt >= before)

        // R-12: a correction is a new version pointing at the original, which stays.
        val fix = doc.post(url, Consultation(reason = "Tos seca", replacesId = original.id)).body<Consultation>()
        assertEquals(HttpStatusCode.Conflict, doc.post(url, Consultation(reason = "Otra", replacesId = original.id)).status)
        assertEquals(HttpStatusCode.BadRequest, doc.post(url, Consultation(reason = "Otra", replacesId = 9999)).status)

        // R-11: the list names the author by their profile.
        doc.put("/auth/profile") { contentType(ContentType.Application.Json); setBody(Profile(name = "Dra. Ana Ruiz")) }
        val list = doc.get(url).body<List<Consultation>>()
        assertEquals(listOf(paper.id, original.id, fix.id), list.map { it.id })
        assertEquals("Dra. Ana Ruiz", list[1].authorName)
        assertEquals("Tos", list[1].reason)
        assertEquals(fix.id, list[1].replacedById)
        assertEquals(original.id, list[2].replacesId)
        assertTrue(list[0].transcribedFromPaper)

        // No way to edit or delete one.
        assertTrue(doc.put("$url/${original.id}").status in setOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed))
        assertTrue(doc.delete("$url/${original.id}").status in setOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed))
        assertTrue(doc.put(url).status in setOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed))
        assertTrue(doc.delete(url).status in setOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed))
        assertEquals(3, doc.get(url).body<List<Consultation>>().size)

        // R-22: writes and reads are logged.
        val actions = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.map { it.action }
        assertEquals(4, actions.count { it == AccessAction.CREATE }) // the patient + three consultations
        assertTrue(AccessAction.READ in actions)

        // R-11: a correction sent without a visit time still says when the patient was seen; createdAt stays its own.
        val paperFix = doc.post(url, Consultation(reason = "Fiebre alta", replacesId = paper.id)).body<Consultation>()
        assertEquals(paper.attendedAt, paperFix.attendedAt)
        assertTrue(paperFix.createdAt > paper.attendedAt!!)
        // R-26: being the same visit, it stays «transcribed from paper»; so does one that sends the mark itself.
        assertTrue(paperFix.transcribedFromPaper)
        val again = doc.post(url, Consultation(reason = "Fiebre", replacesId = paperFix.id, attendedAt = paper.attendedAt, transcribedFromPaper = true)).body<Consultation>()
        assertTrue(doc.get(url).body<List<Consultation>>().single { it.id == again.id }.transcribedFromPaper)
        // Moved to another visit time without the mark, it is no longer that paper record.
        assertFalse(doc.post(url, Consultation(reason = "Fiebre", replacesId = again.id, attendedAt = paper.attendedAt!! - 1)).body<Consultation>().transcribedFromPaper)
    }

    @Test
    fun rejectsInventedCodesFutureDatesStrangersAndMissingPatients() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE))
        }
        val url = "/clinics/${clinic.id}/patients/1700000001/consultations"

        val invented = doc.post(url, Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("Z99.99", "inventado", DiagnosisKind.DEFINITIVO))))
        assertEquals(HttpStatusCode.BadRequest, invented.status)
        assertEquals(listOf("DIAGNOSIS_UNKNOWN"), invented.body<List<String>>())
        val future = doc.post(url, Consultation(reason = "Tos", attendedAt = System.currentTimeMillis() + 86_400_000))
        assertEquals(listOf("ATTENDED_IN_FUTURE"), future.body<List<String>>())

        assertEquals(HttpStatusCode.NotFound, doc.post("/clinics/${clinic.id}/patients/nadie/consultations", Consultation(reason = "Tos")).status)
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").post(url, Consultation(reason = "Tos")).status)
        assertEquals(HttpStatusCode.NotFound, signUp("otra@clinica.com").get(url).status)
        assertEquals(emptyList(), doc.get(url).body<List<Consultation>>())
    }

    @Test
    fun receptionGetsForbiddenWhileMedicineListsAndCreates() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val centro = clinic.branches.single()
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "medico@clinica.com" to StaffType.MEDICINA)) {
            admin.post("/clinics/${clinic.id}/members") {
                contentType(ContentType.Application.Json)
                setBody(Member(email, Role.WORKER, centro.id, staffType = type))
            }
        }
        admin.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = centro.id))
        }
        val url = "/clinics/${clinic.id}/patients/1700000001/consultations"

        // R-21: consultations are clinical data; reception sees only identification.
        val reception = signUp("recepcion@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, reception.get(url).status)
        assertEquals(HttpStatusCode.Forbidden, reception.post(url, Consultation(reason = "Tos")).status)

        val doctor = signUp("medico@clinica.com")
        assertEquals(HttpStatusCode.Created, doctor.post(url, Consultation(reason = "Tos")).status)
        assertEquals(listOf("Tos"), doctor.get(url).body<List<Consultation>>().map { it.reason })
    }
}
