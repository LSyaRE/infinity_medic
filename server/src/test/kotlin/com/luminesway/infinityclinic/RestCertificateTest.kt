package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportedPatientRecord
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.TerminateRequest
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.RestCertificate
import com.luminesway.infinityclinic.consultations.RestCertificateError
import com.luminesway.infinityclinic.consultations.validate
import com.luminesway.infinityclinic.consultations.validateInEcuador
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import com.luminesway.infinityclinic.pdf.GALAPAGOS_ZONE
import com.luminesway.infinityclinic.pdf.PDF_ZONE
import com.luminesway.infinityclinic.pdf.branchZone
import com.luminesway.infinityclinic.pdf.confidentialPdf
import org.jetbrains.exposed.v1.core.ResultRow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import java.time.Instant
import kotlin.test.*

private fun day(d: LocalDate) = "${d.day.toString().padStart(2, '0')}/${d.month.number.toString().padStart(2, '0')}/${d.year}"

/** R-44, R-12, R-21, R-22: rest certificates are issued within the day limit, annulled by a new one, and printed. */
class RestCertificateTest {

    private suspend fun HttpClient.issue(url: String, c: RestCertificate) =
        post(url) { contentType(ContentType.Application.Json); setBody(c) }

    @Test
    fun issueWithinTheLimitAnnulByReplacingAndPrint() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        doc.put("/auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(Profile(name = "Dra. Ana Ruiz", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1234-5678"))
        }
        val clinic = doc.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1", city = "Quito", typology = Typology.HEALTH_CENTER_A))))
        }.body<Clinic>()
        val branchId = clinic.branches.single().id
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "enfermera@clinica.com" to StaffType.ENFERMERIA)) {
            doc.post("/clinics/${clinic.id}/members") {
                contentType(ContentType.Application.Json)
                setBody(Member(email, Role.WORKER, branchId, staffType = type))
            }
        }
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branchId))
        }
        val patientUrl = "/clinics/${clinic.id}/patients/1700000001"
        val flu = Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)
        // Seen two days ago, recorded now: rest may start that day (R-44, R-11).
        val seenAt = System.currentTimeMillis() - 2 * 86_400_000L
        val seen = Instant.ofEpochMilli(seenAt).atZone(PDF_ZONE).toLocalDate().toKotlinLocalDate()
        val consultation = doc.post("$patientUrl/consultations") {
            contentType(ContentType.Application.Json)
            setBody(Consultation(reason = "Tos", diagnoses = listOf(flu), branchId = branchId, attendedAt = seenAt))
        }.body<Consultation>()
        val url = "$patientUrl/rest-certificates"
        val threeDays = RestCertificate(consultation.id, seen, seen.plus(2, DateTimeUnit.DAY), flu, employer = "ACME")

        // R-44: rest starts between the visit and the day it is issued; the day limit counts from that start.
        for (from in listOf(seen.minus(1, DateTimeUnit.DAY), seen.plus(3, DateTimeUnit.DAY))) {
            val outside = doc.issue(url, threeDays.copy(from = from, to = from))
            assertEquals(HttpStatusCode.BadRequest, outside.status)
            assertEquals(listOf("START_OUT_OF_RANGE"), outside.body<List<String>>())
        }

        // R-44: a general practitioner in outpatient care (1st level) gives at most 3 days.
        val tooLong = doc.issue(url, threeDays.copy(to = seen.plus(3, DateTimeUnit.DAY)))
        assertEquals(HttpStatusCode.BadRequest, tooLong.status)
        assertEquals(listOf("TOO_MANY_DAYS"), tooLong.body<List<String>>())
        assertEquals(HttpStatusCode.BadRequest, doc.issue(url, threeDays.copy(diagnosis = Diagnosis("K02.1", "", DiagnosisKind.DEFINITIVO))).status)
        // R-21: reception sees no clinical data; a nurse sees it but can't issue certificates.
        val reception = signUp("recepcion@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, reception.get(url).status)
        assertEquals(HttpStatusCode.Forbidden, reception.issue(url, threeDays).status)
        assertEquals(HttpStatusCode.Forbidden, signUp("enfermera@clinica.com").issue(url, threeDays).status)

        val issued = doc.issue(url, threeDays.copy(authorEmail = "otro@clinica.com"))
        assertEquals(HttpStatusCode.Created, issued.status)
        val original = issued.body<RestCertificate>()
        assertEquals("doc@clinica.com", original.authorEmail) // R-11: the token's account, whatever is sent
        assertEquals(3, original.days)
        assertTrue(original.diagnosis.description.isNotEmpty()) // the consultation's copy

        // R-12: no edit nor delete; annulling is a new certificate pointing at the original, which stays.
        assertFalse(doc.delete("$url/${original.id}").status.isSuccess())
        val replacement = doc.issue(url, threeDays.copy(to = seen.plus(1, DateTimeUnit.DAY), replacesId = original.id)).body<RestCertificate>()
        assertEquals(HttpStatusCode.Conflict, doc.issue(url, threeDays.copy(replacesId = original.id)).status)
        assertEquals(HttpStatusCode.BadRequest, doc.issue(url, threeDays.copy(replacesId = 9999)).status)
        val listed = doc.get(url).body<List<RestCertificate>>()
        assertEquals(listOf(original.id, replacement.id), listed.map { it.id })
        assertEquals(replacement.id, listed.first().replacedById)

        // R-11, R-42: a later profile edit doesn't reach the issued certificate.
        doc.put("/auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(Profile(name = "Dr. Pedro Mora", profession = Profession.MEDICINE, acessRegistration = "9999-0000"))
        }
        val response = doc.get("$url/${original.id}/pdf")
        assertEquals(HttpStatusCode.OK, response.status)
        val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
        assertTrue(Regex("""certificado-[0-9a-z]+\.pdf""").containsMatchIn(disposition), disposition)
        Loader.loadPDF(response.body<ByteArray>()).use { pdf ->
            assertFalse("Torres" in pdf.documentInformation.title.orEmpty())
            val text = PDFTextStripper().getText(pdf)
            for (expected in listOf(
                "CONFIDENCIAL", "Días de reposo: 3 (tres) días", "Desde: ${day(seen)}", "Hasta: ${day(seen.plus(2, DateTimeUnit.DAY))}", "J06.9",
                "Torres Ana", "1700000001", "ACME", "Norte", "Quito", "Registro ACESS: 1234-5678", "ANULADO",
                "Dra. Ana Ruiz",
            )) assertTrue(expected in text, "$expected not in:\n$text")
            assertFalse("Pedro Mora" in text || "9999-0000" in text, text)
        }
        assertEquals(HttpStatusCode.NotFound, doc.get("$url/9999/pdf").status)
        val printed = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(AccessAction.PRINT, printed.action)

        // R-41, R-33: in the patient's export, and gone with the clinic once exported.
        assertEquals(2, doc.get("$patientUrl/export").body<ExportedPatientRecord>().restCertificates.size)
        doc.get("/clinics/${clinic.id}/export")
        val terminated = doc.post("/clinics/${clinic.id}/terminate") { contentType(ContentType.Application.Json); setBody(TerminateRequest("Norte")) }
        assertEquals(HttpStatusCode.OK, terminated.status)
    }

    /** A clinic, a patient seen today with J06.9, and a 1-day certificate for it; returns the certificates URL and it. */
    private suspend fun ApplicationTestBuilder.setUp(doc: HttpClient): Pair<String, RestCertificate> {
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1", city = "Quito")))).body<Clinic>()
        val branchId = clinic.branches.single().id
        doc.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branchId))
        val patientUrl = "/clinics/${clinic.id}/patients/1700000001"
        val flu = Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)
        val consultation = doc.postJson("$patientUrl/consultations", Consultation(reason = "Tos", diagnoses = listOf(flu), branchId = branchId)).body<Consultation>()
        val seen = Instant.ofEpochMilli(consultation.createdAt).atZone(PDF_ZONE).toLocalDate().toKotlinLocalDate()
        return "$patientUrl/rest-certificates" to RestCertificate(consultation.id, seen, seen, flu)
    }

    @Test
    fun certificateNeedsACompleteProfile() = testApplication {
        // R-42 (F3): name, valid cédula, profession and ACESS registration before issuing.
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, oneDay) = setUp(doc)
        val refused = doc.issue(url, oneDay)
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertEquals(listOf("PROFILE_INCOMPLETE"), refused.body<List<String>>())
        doc.completeProfile()
        assertEquals(HttpStatusCode.Created, doc.issue(url, oneDay).status)
    }

    @Test
    fun certificatePdfSaysTheSpecialtyIsSelfDeclared() = testApplication {
        // R-44 (F3, decision D-F3-1 option A): the specialty that allows 7 days is the professional's own statement.
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        doc.completeProfile(specialty = "Pediatría")
        val (url, oneDay) = setUp(doc)
        val id = doc.issue(url, oneDay).body<RestCertificate>().id
        val text = Loader.loadPDF(doc.get("$url/$id/pdf").body<ByteArray>()).use { PDFTextStripper().getText(it) }
        assertContains(text, "Especialidad (declarada por el profesional): Pediatría")
    }

    @Test
    fun aGalapagosEveningIsAcceptedThoughTheMainlandIsAlreadyOnTheNextDay() {
        // R-44, R-11: seen at 23:30 and issued at 23:40 in Galápagos (UTC-6), already 00:30 the next day on the mainland.
        val seen = Instant.parse("2026-12-04T05:30:00Z").toEpochMilli()
        val issued = seen + 10 * 60_000
        val flu = Diagnosis("J06.9", "Rinofaringitis", DiagnosisKind.DEFINITIVO)
        fun check(from: LocalDate) = validateInEcuador(seen, issued) { attendedOn, issuedOn ->
            RestCertificate(1, from, from, flu).validate(StaffType.MEDICINA, null, null, listOf(flu), attendedOn, issuedOn)
        }
        // The app there offers the 3rd (its today, the day of the visit): the server agrees.
        assertEquals(emptySet(), check(LocalDate(2026, 12, 3)))
        assertEquals(emptySet(), check(LocalDate(2026, 12, 4))) // the mainland's today
        assertEquals(emptySet(), check(LocalDate(2026, 12, 5))) // the day after the mainland's visit day (C25)
        // Never before the visit nor after the day of issue (or the day after the visit) in any Ecuador time.
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 12, 2)))
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 12, 6)))
    }

    @Test
    fun aGalapagosBranchPrintsItsOwnDayNearMidnight() {
        // R-44: 23:30 of the 3rd in Galápagos is already the 4th on the mainland.
        val issuedAt = Instant.parse("2026-12-04T05:30:00Z").toEpochMilli()
        fun zoneOf(city: String?, address: String) =
            branchZone(ResultRow.createAndFillValues(mapOf(Branches.city to city, Branches.address to address)))
        assertEquals(GALAPAGOS_ZONE, zoneOf("Puerto Ayora", "Av. Charles Darwin"))
        assertEquals(GALAPAGOS_ZONE, zoneOf(null, "Malecón, San Cristóbal, GALÁPAGOS"))
        assertEquals(PDF_ZONE, zoneOf("Quito", "Av. 1"))
        assertEquals(PDF_ZONE, branchZone(null))
        // C32: a province, once set, wins over the keyword guess both ways.
        fun zoneIn(province: Province, city: String) =
            branchZone(ResultRow.createAndFillValues(mapOf(Branches.province to province.name, Branches.city to city, Branches.address to "")))
        assertEquals(GALAPAGOS_ZONE, zoneIn(Province.GALAPAGOS, "Santa Cruz"))
        assertEquals(PDF_ZONE, zoneIn(Province.GUAYAS, "Calle Galápagos y Malecón"))
        val pdf = confidentialPdf("Certificado", issuedAt, zoneOf("Puerto Ayora", "")) { field("Lugar y fecha", date(issuedAt, time = false)) }
        val text = Loader.loadPDF(pdf).use { PDFTextStripper().getText(it) }
        assertTrue("Lugar y fecha: 03/12/2026" in text, text)
        assertTrue("Emitido el 03/12/2026 23:30" in text, text) // the footer too
    }
}
