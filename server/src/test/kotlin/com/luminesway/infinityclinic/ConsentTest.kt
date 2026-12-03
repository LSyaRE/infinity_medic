package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportedPatientRecord
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.CONSENT_DECLARATION_TEXT
import com.luminesway.infinityclinic.consultations.CONSENT_REFUSAL_TEXT
import com.luminesway.infinityclinic.consultations.CONSENT_REVOCATION_TEXT
import com.luminesway.infinityclinic.consultations.Consent
import com.luminesway.infinityclinic.consultations.ConsentAttachment
import com.luminesway.infinityclinic.consultations.ConsentProcedure
import com.luminesway.infinityclinic.consultations.ConsentStatus
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.ProcedureKind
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
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.Base64
import kotlin.test.*

/** Sections a–f filled in, as a professional would. */
fun consentProcedure() = ConsentProcedure(
    title = "Endoscopia digestiva alta", kind = ProcedureKind.DIAGNOSTICO, description = "Revisar el esófago y el estómago",
    howPerformed = "Con un tubo flexible por la boca", duration = "20 minutos", benefits = "Encontrar la causa del dolor",
    frequentRisks = "Molestia de garganta", rareRisks = "Perforación", alternatives = "Radiografía con contraste",
    aftercare = "Ayuno de 2 horas", consequences = "No conocer la causa del dolor",
)

/** R-15, R-06, R-12, R-21, R-22: informed consents are taken, revoked by a new record, signed by whom they must and printed. */
class ConsentTest {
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

    private suspend fun HttpClient.send(url: String, c: Consent) = post(url) { contentType(ContentType.Application.Json); setBody(c) }

    private suspend fun HttpClient.pdfText(url: String): String {
        val response = get(url)
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(Regex("""consentimiento-[0-9a-z]+\.pdf""").containsMatchIn(response.headers[HttpHeaders.ContentDisposition].orEmpty()))
        return Loader.loadPDF(response.body<ByteArray>()).use { pdf ->
            assertFalse("Torres" in pdf.documentInformation.title.orEmpty()) // R-40
            PDFTextStripper().getText(pdf).replace(Regex("\\s+"), " ") // lines wrap anywhere
        }
    }

    @Test
    fun acceptRevokeRefuseAttachAndPrint() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val branchId = clinic.branches.single().id
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "enfermera@clinica.com" to StaffType.ENFERMERIA)) {
            doc.post("/clinics/${clinic.id}/members") { contentType(ContentType.Application.Json); setBody(Member(email, Role.WORKER, branchId, staffType = type)) }
        }
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branchId))
        }
        val patientUrl = "/clinics/${clinic.id}/patients/1700000001"
        val consultation = doc.post("$patientUrl/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Dolor", branchId = branchId)) }
            .body<Consultation>()
        val url = "$patientUrl/consents"
        val accepted = Consent(consultation.id, ConsentStatus.ACEPTADO, consentProcedure())

        // R-21: reception sees no clinical data; a nurse reads but doesn't take consents.
        val reception = signUp("recepcion@clinica.com")
        val nurse = signUp("enfermera@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, reception.get(url).status)
        assertEquals(HttpStatusCode.Forbidden, nurse.send(url, accepted).status)
        assertEquals(HttpStatusCode.OK, nurse.get(url).status)
        assertEquals(listOf("PROCEDURE_REQUIRED"), doc.send(url, accepted.copy(procedure = null)).body<List<String>>())
        assertEquals(listOf("ORIGINAL_REQUIRED"), doc.send(url, Consent(consultation.id, ConsentStatus.REVOCADO)).body<List<String>>())

        val original = doc.send(url, accepted.copy(authorEmail = "otro@clinica.com")).also { assertEquals(HttpStatusCode.Created, it.status) }.body<Consent>()
        assertEquals("doc@clinica.com", original.authorEmail) // R-11
        assertNull(original.representativeName) // an adult signs herself

        // R-12: revoking adds a record; both stay and the one in force reads REVOCADO.
        assertFalse(doc.delete("$url/${original.id}").status.isSuccess())
        val revocation = doc.send(url, Consent(consultation.id, ConsentStatus.REVOCADO, replacesId = original.id)).body<Consent>()
        assertEquals(HttpStatusCode.Conflict, doc.send(url, Consent(consultation.id, ConsentStatus.REVOCADO, replacesId = original.id)).status)
        assertEquals(HttpStatusCode.BadRequest, doc.send(url, Consent(consultation.id, ConsentStatus.REVOCADO, replacesId = revocation.id)).status)
        val listed = doc.get(url).body<List<Consent>>()
        assertEquals(listOf(original.id, revocation.id), listed.map { it.id })
        assertEquals(ConsentStatus.ACEPTADO, listed[0].status)
        assertEquals(ConsentStatus.REVOCADO, listed[0].effectiveStatus)
        assertEquals(consentProcedure(), listed[0].procedure)

        // AM 5316: a refusal the patient won't sign needs an outside witness; a refusal can't be revoked.
        val refused = Consent(consultation.id, ConsentStatus.NEGADO, consentProcedure(), refusedToSign = true)
        assertEquals(listOf("WITNESS_REQUIRED"), doc.send(url, refused).body<List<String>>())
        val refusal = doc.send(url, refused.copy(witnessName = "Pedro Paz", witnessDocument = "0912345678")).body<Consent>()
        assertEquals(HttpStatusCode.BadRequest, doc.send(url, Consent(consultation.id, ConsentStatus.REVOCADO, replacesId = refusal.id)).status)

        // Form 024 with its fixed texts word for word.
        val acceptedPdf = doc.pdfText("$url/${original.id}/pdf")
        for (expected in listOf("CONFIDENCIAL", "Endoscopia digestiva alta", "Torres Ana", "1700000001", "Norte", "REVOCADO", CONSENT_DECLARATION_TEXT, "Firma del paciente", "Huella")) {
            assertTrue(expected in acceptedPdf, "$expected not in:\n$acceptedPdf")
        }
        val revocationPdf = doc.pdfText("$url/${revocation.id}/pdf")
        for (expected in listOf(CONSENT_REVOCATION_TEXT, "Fecha del consentimiento revocado", "Endoscopia digestiva alta")) {
            assertTrue(expected in revocationPdf, "$expected not in:\n$revocationPdf")
        }
        val refusalPdf = doc.pdfText("$url/${refusal.id}/pdf")
        for (expected in listOf(CONSENT_REFUSAL_TEXT, "se negó a firmar", "Testigo", "Pedro Paz", "0912345678")) {
            assertTrue(expected in refusalPdf, "$expected not in:\n$refusalPdf")
        }
        assertFalse(CONSENT_DECLARATION_TEXT in refusalPdf)
        assertEquals(HttpStatusCode.NotFound, doc.get("$url/9999/pdf").status)
        assertEquals(AccessAction.PRINT, doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first().action)

        // The signed scan: by its magic bytes, once.
        fun attachment(bytes: ByteArray) = ConsentAttachment(Base64.getEncoder().encodeToString(bytes))
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val attachUrl = "$url/${original.id}/attachment"
        val notImage = nurse.post(attachUrl) { contentType(ContentType.Application.Json); setBody(attachment("<svg onload=x>".toByteArray())) }
        assertEquals(listOf("ATTACHMENT_INVALID"), notImage.body<List<String>>())
        assertEquals(HttpStatusCode.Created, nurse.post(attachUrl) { contentType(ContentType.Application.Json); setBody(attachment(png)) }.status)
        assertEquals(HttpStatusCode.Conflict, doc.post(attachUrl) { contentType(ContentType.Application.Json); setBody(attachment(png)) }.status)
        val scan = doc.get(attachUrl)
        assertEquals(ContentType.Image.PNG, scan.contentType()?.withoutParameters())
        assertContentEquals(png, scan.body<ByteArray>())
        assertEquals(HttpStatusCode.Forbidden, reception.get(attachUrl).status)
        assertTrue(doc.get(url).body<List<Consent>>().first().hasAttachment)

        // R-41: in the patient's export, with the scan.
        val record = doc.get("$patientUrl/export").body<ExportedPatientRecord>()
        assertEquals(3, record.consents.size)
        assertEquals(original.id, record.consentAttachments.single().consentId)
    }

    @Test
    fun aMinorConsentsThroughTheRepresentative() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(
                PatientSummary(
                    firstSurname = "Torres", firstName = "Leo", document = "1700000002", birthDate = LocalDate(2020, 1, 1), sex = Sex.MALE,
                    representativeName = "Luis Torres", representativeDocument = "1710034065", representativeRelation = "Padre", representativePhone = "0991234567",
                ),
            )
        }
        val patientUrl = "/clinics/${clinic.id}/patients/1700000002"
        val consultation = doc.post("$patientUrl/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Dolor")) }.body<Consultation>()
        val url = "$patientUrl/consents"
        val accepted = Consent(consultation.id, ConsentStatus.ACEPTADO, consentProcedure())

        // AM 5316, R-06: the father signs, and his details are copied into the consent.
        val consent = doc.send(url, accepted).body<Consent>()
        assertEquals("Luis Torres", consent.representativeName)
        assertEquals("Padre", consent.representativeRelation)
        val pdf = doc.pdfText("$url/${consent.id}/pdf")
        for (expected in listOf("Firma del representante legal", "Luis Torres", "1710034065", "Padre", "0991234567")) {
            assertTrue(expected in pdf, "$expected not in:\n$pdf")
        }

        // A minor's record from before R-06, without a representative: no consent until it has one.
        transaction(db) { Patients.update({ Patients.document eq "1700000002" }) { it[representativeName] = null } }
        val refused = doc.send(url, accepted)
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertEquals(listOf("REPRESENTATIVE_REQUIRED"), refused.body<List<String>>())
    }

    @Test
    fun aCatastrophicPatientsFormShowsTheDocumentNotTheName() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, catastrophic = true))
        }
        val patientUrl = "/clinics/${clinic.id}/patients/1700000001"
        val consultation = doc.post("$patientUrl/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Dolor")) }.body<Consultation>()
        val consent = doc.send("$patientUrl/consents", Consent(consultation.id, ConsentStatus.ACEPTADO, consentProcedure())).body<Consent>()

        // R-08: a catastrophic disease prints the document, never the name.
        val pdf = doc.pdfText("$patientUrl/consents/${consent.id}/pdf")
        assertTrue("1700000001" in pdf)
        assertFalse("Torres" in pdf, pdf)
    }
}
