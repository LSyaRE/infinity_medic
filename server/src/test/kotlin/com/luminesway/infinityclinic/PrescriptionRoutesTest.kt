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
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionItem
import com.luminesway.infinityclinic.consultations.PrescriptionStatus
import com.luminesway.infinityclinic.consultations.SYNC_CREATED_AT_HEADER
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlinx.serialization.json.Json
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import kotlin.test.*

/** R-43 (verified parts), R-12, R-21, R-22, R-40, R-42: prescriptions are issued by prescribers only and never edited. */
class PrescriptionRoutesTest {


    private val item = PrescriptionItem("Amoxicilina", "Amoxil", "500 mg", "cápsula", "oral", "cápsulas", "1 cápsula", "cada 8 horas", 7, quantityAmount = 21)

    @Test
    fun issueVoidPrintAndExport() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        doc.put("/auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(Profile(name = "Dra. Ana Ruiz", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1005-2019-123"))
        }
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val branch = clinic.branches.single().id
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "enfermera@clinica.com" to StaffType.ENFERMERIA)) {
            doc.postJson("/clinics/${clinic.id}/members", Member(email, Role.WORKER, branch, staffType = type))
        }
        doc.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = branch))
        val patient = "/clinics/${clinic.id}/patients/1700000001"
        val withDx = doc.postJson("$patient/consultations", Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)))).body<Consultation>()
        val noDx = doc.postJson("$patient/consultations", Consultation(reason = "Control")).body<Consultation>()
        val url = "$patient/prescriptions"

        // LOS art. 168, R-21: reception and nursing can't issue; nursing still reads, reception doesn't.
        val nurse = signUp("enfermera@clinica.com")
        val reception = signUp("recepcion@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, nurse.postJson(url, Prescription(withDx.id, listOf(item))).status)
        assertEquals(HttpStatusCode.Forbidden, reception.postJson(url, Prescription(withDx.id, listOf(item))).status)
        assertEquals(HttpStatusCode.OK, nurse.get(url).status)
        assertEquals(HttpStatusCode.Forbidden, reception.get(url).status)

        // R-11: author and date are the server's.
        val issued = doc.postJson(url, Prescription(withDx.id, listOf(item), authorEmail = "otro@clinica.com", issuedAt = 1))
        assertEquals(HttpStatusCode.Created, issued.status)
        val original = issued.body<Prescription>()
        assertEquals("doc@clinica.com", original.authorEmail)
        assertTrue(original.issuedAt > 1)
        assertEquals(HttpStatusCode.BadRequest, doc.postJson(url, Prescription(999, listOf(item))).status)

        // ACESS‑2022‑0046: one medicine, at most 90 days, and the consultation's CIE‑10 diagnosis.
        assertEquals(HttpStatusCode.BadRequest, doc.postJson(url, Prescription(withDx.id, listOf(item, item), controlled = true)).status)
        assertEquals(HttpStatusCode.BadRequest, doc.postJson(url, Prescription(withDx.id, listOf(item.copy(durationDays = 91)), controlled = true)).status)
        val noDiagnosis = doc.postJson(url, Prescription(noDx.id, listOf(item), controlled = true))
        assertEquals(HttpStatusCode.BadRequest, noDiagnosis.status)
        assertEquals(listOf("DIAGNOSIS_REQUIRED"), noDiagnosis.body<List<String>>())
        val special = doc.postJson(url, Prescription(withDx.id, listOf(item.copy(genericName = "Clonazepam", brandName = null, durationDays = 90)), controlled = true))
        assertEquals(HttpStatusCode.Created, special.status)

        // R-12: no edit or delete; voiding is a new record and the original stays, once.
        assertNotEquals(HttpStatusCode.OK, doc.put("$url/${original.id}") { contentType(ContentType.Application.Json); setBody(original) }.status)
        assertNotEquals(HttpStatusCode.OK, doc.delete("$url/${original.id}").status)
        val void = doc.postJson(url, Prescription(0, status = PrescriptionStatus.ANULADA, replacesId = original.id)).body<Prescription>()
        assertEquals(original.consultationId, void.consultationId)
        assertTrue(void.items.isEmpty())
        assertEquals(HttpStatusCode.Conflict, doc.postJson(url, Prescription(withDx.id, listOf(item), replacesId = original.id)).status)
        assertEquals(HttpStatusCode.BadRequest, doc.postJson(url, Prescription(0, status = PrescriptionStatus.ANULADA, replacesId = void.id)).status)
        val list = doc.get(url).body<List<Prescription>>()
        val kept = list.single { it.id == original.id }
        assertEquals(original.items, kept.items)
        assertEquals(void.id, kept.replacedById)

        // R-11, R-42: the profile is copied when issuing; editing it later doesn't change the issued prescription.
        doc.put("/auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(Profile(name = "Dr. Pedro Mora", cedula = "0102030400", profession = Profession.DENTISTRY, specialty = "Endodoncia", acessRegistration = "9999-2024-999"))
        }
        assertEquals("Dra. Ana Ruiz", doc.get(url).body<List<Prescription>>().single { it.id == original.id }.authorName)

        // R-40, R-42: confidential PDF with the prescriber's details, generic first; anonymous file name; logged.
        assertEquals(HttpStatusCode.NotFound, doc.get("$url/${void.id}/pdf").status)
        assertEquals(HttpStatusCode.Forbidden, reception.get("$url/${original.id}/pdf").status)
        val response = doc.get("$url/${original.id}/pdf")
        assertEquals(HttpStatusCode.OK, response.status)
        val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
        assertTrue(Regex("""receta-[0-9a-z]+\.pdf""").containsMatchIn(disposition), disposition)
        assertFalse("1700000001" in disposition)
        Loader.loadPDF(response.body<ByteArray>()).use { pdf ->
            val text = PDFTextStripper().getText(pdf)
            assertTrue("CONFIDENCIAL" in text)
            assertTrue("Amoxicilina (Amoxil) 500 mg" in text, text)
            for (expected in listOf("Dra. Ana Ruiz", "Medicina", "0102030400", "1005-2019-123", "ANULADA")) assertTrue(expected in text, expected)
            for (later in listOf("Pedro Mora", "Odontología", "Endodoncia", "9999-2024-999")) assertFalse(later in text, later)
            assertFalse("Torres" in pdf.documentInformation.title.orEmpty())
        }
        val printed = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(AccessAction.PRINT, printed.action)
        Loader.loadPDF(doc.get("$url/${special.body<Prescription>().id}/pdf").body<ByteArray>()).use { pdf ->
            assertTrue("J06.9" in PDFTextStripper().getText(pdf))
        }

        // R-41, R-33: prescriptions travel in the patient's export, and terminating the clinic erases them too.
        val record = Json.decodeFromString<ExportedPatientRecord>(doc.get("$patient/export").bodyAsText())
        assertEquals(list.map { it.id }, record.prescriptions.map { it.id })
        doc.get("/clinics/${clinic.id}/export")
        assertEquals(HttpStatusCode.OK, doc.postJson("/clinics/${clinic.id}/terminate", TerminateRequest("Norte")).status)
    }

    @Test
    fun onlyTheAuthorOrTheAdminVoidsAndControlledNeedsADocument() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val branch = clinic.branches.single().id
        admin.postJson("/clinics/${clinic.id}/members", Member("medico@clinica.com", Role.WORKER, branch, staffType = StaffType.MEDICINA))
        val colleague = signUp("medico@clinica.com")
        admin.completeProfile()
        colleague.completeProfile(name = "Dr. Pedro Mora")
        val dx = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO))
        fun patient(document: String, type: DocumentType?) = PatientSummary(
            firstSurname = "Torres", firstName = "Luis", document = document, documentType = type,
            birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = branch,
        )
        val url = "/clinics/${clinic.id}/patients/1700000001/prescriptions"
        admin.postJson("/clinics/${clinic.id}/patients", patient("1700000001", null))
        val consultation = admin.postJson("/clinics/${clinic.id}/patients/1700000001/consultations", Consultation(reason = "Ansiedad", diagnoses = dx)).body<Consultation>()
        suspend fun HttpClient.issue() = postJson(url, Prescription(consultation.id, listOf(item))).body<Prescription>()
        fun voiding(p: Prescription) = Prescription(0, status = PrescriptionStatus.ANULADA, replacesId = p.id)

        // R-43 (C09, decision 4): another prescriber can neither void nor reissue someone else's prescription.
        val byAdmin = admin.issue()
        assertEquals(HttpStatusCode.Forbidden, colleague.postJson(url, voiding(byAdmin)).status)
        assertEquals(HttpStatusCode.Forbidden, colleague.postJson(url, Prescription(consultation.id, listOf(item), replacesId = byAdmin.id)).status)
        // Its author can, and so can the clinic's administrator; the voiding stays in the access log (R-22).
        assertEquals(HttpStatusCode.Created, colleague.postJson(url, voiding(colleague.issue())).status)
        assertEquals(HttpStatusCode.Created, admin.postJson(url, voiding(colleague.issue())).status)
        val logged = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(AccessAction.CREATE to "admin@clinica.com", logged.action to logged.email)

        // R-43 (C09, decision 5): a controlled prescription with a passport is fine; without a document, refused. C34: it
        // goes by the stored type, so a 17-digit passport passes and a SIN_DOCUMENTO patient doesn't.
        val controlled = Prescription(0, listOf(item.copy(genericName = "Clonazepam", brandName = null)), controlled = true)
        for ((document, type, status) in listOf(
            Triple("AB123456", DocumentType.PASAPORTE, HttpStatusCode.Created),
            Triple("12345678901234567", DocumentType.PASAPORTE, HttpStatusCode.Created),
            Triple("76543210987654321", DocumentType.SIN_DOCUMENTO, HttpStatusCode.BadRequest),
        )) {
            assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/patients", patient(document, type)).status, document)
            val base = "/clinics/${clinic.id}/patients/$document"
            val c = admin.postJson("$base/consultations", Consultation(reason = "Ansiedad", diagnoses = dx)).body<Consultation>()
            val response = admin.postJson("$base/prescriptions", controlled.copy(consultationId = c.id))
            assertEquals(status, response.status, document)
            if (status == HttpStatusCode.BadRequest) assertEquals(listOf("CONTROLLED_NO_DOCUMENT"), response.body<List<String>>())
        }
    }

    /** A clinic with one branch (in [city]), a patient and a consultation; returns the prescriptions URL and the consultation. */
    private suspend fun ApplicationTestBuilder.setUp(
        doc: HttpClient, city: String? = null, birth: LocalDate = LocalDate(1990, 1, 1), allergies: String? = null,
        complete: Boolean = true,
    ): Pair<String, Long> {
        if (complete) doc.completeProfile()
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1", city = city)))).body<Clinic>()
        val branch = clinic.branches.single().id
        doc.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = birth, sex = Sex.MALE, branchId = branch, allergies = allergies,
            representativeName = "Rosa Torres", representativeDocument = "1710034065", representativeRelation = "Madre", representativePhone = "0991234567"))
        val patient = "/clinics/${clinic.id}/patients/1700000001"
        val consultation = doc.postJson("$patient/consultations", Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.DEFINITIVO)))).body<Consultation>()
        return "$patient/prescriptions" to consultation.id
    }

    @Test
    fun syncedPrescriptionWithoutAmountIsAccepted() = testApplication {
        // R-43 (F3): a desktop sync of the account's own prescription issued before F3 keeps its free quantity.
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, consultationId) = setUp(doc)
        val legacy = Prescription(consultationId, listOf(item.copy(quantity = "21 cápsulas", quantityAmount = null)), authorEmail = "doc@clinica.com")
        val past = System.currentTimeMillis() - 86_400_000
        val res = doc.post(url) { header(SYNC_CREATED_AT_HEADER, "$past"); contentType(ContentType.Application.Json); setBody(legacy) }
        assertEquals(HttpStatusCode.Created, res.status)
        val fresh = doc.postJson(url, legacy)
        assertEquals(HttpStatusCode.BadRequest, fresh.status)
        assertEquals(listOf("QUANTITY_AMOUNT_INVALID"), fresh.body<List<String>>())
    }

    @Test
    fun indicationsAreStoredWithThePrescription() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, consultationId) = setUp(doc)
        doc.postJson(url, Prescription(consultationId, listOf(item), warningSigns = " Fiebre ", recommendations = " "))
        val listed = doc.get(url).body<List<Prescription>>().single()
        assertEquals("Fiebre", listed.warningSigns)
        assertNull(listed.recommendations)
    }

    private suspend fun pdfText(response: HttpResponse): String =
        Loader.loadPDF(response.readRawBytes()).use { PDFTextStripper().getText(it) }

    @Test
    fun prescriptionPdfHasEverythingTheAgreementAsks() = testApplication {
        // R-43 (AM 0031-2020 art. 6 ⚠️): city, age in years and months under 5, allergies, CIE-10 on every prescription,
        // quantity in numbers and words, antimicrobial validity and the tear-off indications.
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val birth = Clock.System.todayIn(TimeZone.of("America/Guayaquil")).minus(DatePeriod(years = 2, months = 3))
        val (url, consultationId) = setUp(doc, city = "Quito", birth = birth, allergies = "Penicilina")
        doc.putJson("/auth/profile", Profile(name = "Dra. Ana Ruiz", cedula = "0102030400", profession = Profession.MEDICINE, acessRegistration = "1005-2019-123", phone = "0991112222"))
        val id = doc.postJson(
            url,
            Prescription(
                consultationId, listOf(item.copy(antimicrobial = true)),
                warningSigns = "Fiebre de más de 3 días", recommendations = "Abundantes líquidos",
            ),
        ).body<Prescription>().id
        val text = pdfText(doc.get("$url/$id/pdf"))
        for (expected in listOf(
            "Ciudad: Quito", "Edad: 2 años 3 meses", "Alergias: Penicilina", "J06.9", "Cantidad: 21 (veintiuno) cápsulas",
            "válida por 3 días", "Recortar por aquí", "Signos de alarma: Fiebre de más de 3 días", "Recomendaciones: Abundantes líquidos",
            "Teléfono: 0991112222",
        )) assertContains(text, expected)
        assertFalse("Registro de la prescripción" in text) // only on controlled ones
        assertTrue(text.indexOf("Indicaciones para el paciente") < text.lastIndexOf("Registro ACESS"))
        assertTrue(text.indexOf("Recortar por aquí") < text.lastIndexOf("1. Amoxicilina"))
    }

    @Test
    fun prescriptionPdfSaysWhenNoAllergiesAreRecorded() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, consultationId) = setUp(doc)
        val id = doc.postJson(url, Prescription(consultationId, listOf(item))).body<Prescription>().id
        val text = pdfText(doc.get("$url/$id/pdf"))
        assertContains(text, "Alergias: no registradas")
        assertContains(text, "Ciudad: —")
        assertContains(text, "Edad: 3") // over 5: years only
        assertFalse("meses" in text.substringAfter("Edad:").substringBefore("\n"))
    }

    @Test
    fun legacyPrescriptionPrintsItsFreeQuantity() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, consultationId) = setUp(doc)
        val legacy = Prescription(consultationId, listOf(item.copy(quantity = "21 cápsulas", quantityAmount = null)), authorEmail = "doc@clinica.com")
        val id = doc.post(url) {
            header(SYNC_CREATED_AT_HEADER, "${System.currentTimeMillis() - 86_400_000}"); contentType(ContentType.Application.Json); setBody(legacy)
        }.body<Prescription>().id
        assertContains(pdfText(doc.get("$url/$id/pdf")), "Cantidad: 21 cápsulas")
    }

    @Test
    fun issuingNeedsACompleteProfile() = testApplication {
        // R-42 (F3): name, valid cédula, profession and ACESS registration before issuing.
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val (url, consultationId) = setUp(doc, complete = false)
        val refused = doc.postJson(url, Prescription(consultationId, listOf(item)))
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertEquals(listOf("PROFILE_INCOMPLETE"), refused.body<List<String>>())
        doc.completeProfile()
        assertEquals(HttpStatusCode.Created, doc.postJson(url, Prescription(consultationId, listOf(item))).status)
    }

    @Test
    fun voidingIsAllowedWithAnIncompleteProfile() = testApplication {
        // R-42 (F3): voiding issues nothing, so the administrator voids with an empty profile.
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val (url, consultationId) = setUp(admin, complete = false)
        val clinicId = url.substringAfter("/clinics/").substringBefore('/').toLong()
        val branch = admin.get("/clinics").body<List<Clinic>>().single().branches.single().id
        admin.postJson("/clinics/$clinicId/members", Member("doc@clinica.com", Role.WORKER, branch, staffType = StaffType.MEDICINA))
        val doc = signUp("doc@clinica.com")
        doc.completeProfile()
        val issued = doc.postJson(url, Prescription(consultationId, listOf(item))).body<Prescription>()
        assertEquals(HttpStatusCode.Created, admin.postJson(url, Prescription(0, status = PrescriptionStatus.ANULADA, replacesId = issued.id)).status)
    }
}
