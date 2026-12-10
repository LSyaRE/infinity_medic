package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.agenda.WorkingHours
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.AccessLogLine
import com.luminesway.infinityclinic.audit.accessLogOf
import com.luminesway.infinityclinic.audit.chainIntact
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.Checkpoint
import com.luminesway.infinityclinic.audit.clinicKey
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.setAccessLogKey
import org.jetbrains.exposed.v1.jdbc.insert
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.auth.PasswordConfirmation
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportedClinic
import com.luminesway.infinityclinic.clinics.ExportedClinicalVersion
import com.luminesway.infinityclinic.clinics.ExportedPatient
import com.luminesway.infinityclinic.clinics.ExportedPatientDocument
import com.luminesway.infinityclinic.clinics.ExportedPatientRecord
import com.luminesway.infinityclinic.clinics.ExportedPatientVersion
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.TerminateRequest
import com.luminesway.infinityclinic.clinics.TerminationReceipt
import com.luminesway.infinityclinic.consultations.Consent
import com.luminesway.infinityclinic.consultations.ConsentAttachment
import com.luminesway.infinityclinic.consultations.ConsentStatus
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.ExamOrder
import com.luminesway.infinityclinic.consultations.ExamOrderStatus
import com.luminesway.infinityclinic.consultations.ExamResult
import com.luminesway.infinityclinic.clinics.ExportedExamResult
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlin.io.encoding.Base64
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import org.jetbrains.exposed.v1.core.eq
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.zip.ZipInputStream
import kotlin.test.*
import kotlin.time.Duration.Companion.days

/** R-33: the administrator exports everything, and only an exported clinic can be terminated (erased). */
class ExportTest {

    private fun unzip(bytes: ByteArray): Map<String, String> = buildMap {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) put((zip.nextEntry ?: break).name, zip.readBytes().decodeToString())
        }
    }

    private suspend fun HttpClient.terminate(clinicId: Long, name: String) = post("/clinics/$clinicId/terminate") {
        contentType(ContentType.Application.Json)
        setBody(TerminateRequest(name))
    }

    @Test
    fun exportsEverythingAndTerminatesOnlyAfterAFreshExport() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val centro = clinic.branches.single()
        admin.post("/clinics/${clinic.id}/members") {
            contentType(ContentType.Application.Json)
            setBody(Member("medico@clinica.com", Role.WORKER, centro.id, staffType = StaffType.MEDICINA))
        }
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = centro.id, allergies = "Penicilina")
        val luis = ana.copy(firstName = "Luis", document = "1700000002")
        for (p in listOf(ana, luis)) admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(p) }
        admin.put("/clinics/${clinic.id}/patients/1700000001") { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0991234567", allergies = "Penicilina, látex")) }
        admin.delete("/clinics/${clinic.id}/patients/1700000002") // deleted patients are still the clinic's data
        val url = "/clinics/${clinic.id}/patients/1700000001/consultations"
        val original = admin.post(url) {
            contentType(ContentType.Application.Json)
            setBody(Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "", DiagnosisKind.PRESUNTIVO))))
        }.body<Consultation>()
        admin.post(url) { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Tos seca", replacesId = original.id)) }
        // R-15: a consent with its signed scan, exported and erased with the rest.
        val consents = "/clinics/${clinic.id}/patients/1700000001/consents"
        val consent = admin.post(consents) { contentType(ContentType.Application.Json); setBody(Consent(original.id, ConsentStatus.ACEPTADO, consentProcedure())) }.body<Consent>()
        admin.post("$consents/${consent.id}/attachment") {
            contentType(ContentType.Application.Json)
            setBody(ConsentAttachment(java.util.Base64.getEncoder().encodeToString("%PDF-1.4 firmado".toByteArray())))
        }

        // Only the administrator: a member and a stranger get 404, and can't terminate either.
        for (other in listOf(signUp("medico@clinica.com"), signUp("otro@clinica.com"))) {
            assertEquals(HttpStatusCode.NotFound, other.get("/clinics/${clinic.id}/export").status)
            assertEquals(HttpStatusCode.NotFound, other.terminate(clinic.id, "Norte").status)
        }
        // Not exported yet.
        assertEquals(HttpStatusCode.Conflict, admin.terminate(clinic.id, "Norte").status)

        val response = admin.get("/clinics/${clinic.id}/export")
        assertEquals(HttpStatusCode.OK, response.status)
        // R-40: no name of the clinic or a patient in the file name.
        val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
        assertTrue(Regex("""infinity-clinic-export-\d{4}-\d{2}-\d{2}\.zip""").containsMatchIn(disposition), disposition)
        val files = unzip(response.body<ByteArray>())
        assertEquals(
            setOf("LEEME.txt", "clinica.json", "sucursales.json", "equipo.json", "pacientes.json", "documentos-pacientes.json", "versiones-pacientes.json", "versiones-clinicas.json", "consultas.json", "certificados-reposo.json", "recetas.json", "consentimientos.json", "consentimientos-adjuntos.json", "examenes.json", "examenes-resultados.json", "citas.json", "horarios.json", "bitacora.json", "bitacora-cadena.json", "bitacora-anclas.json"),
            files.keys,
        )
        val json = Json { ignoreUnknownKeys = true }
        val exported = json.decodeFromString<ExportedClinic>(files.getValue("clinica.json"))
        assertEquals("Norte", exported.clinic.name)
        assertEquals("admin@clinica.com", exported.adminEmail)
        assertEquals(listOf("Centro"), json.decodeFromString<List<Branch>>(files.getValue("sucursales.json")).map { it.name })
        assertEquals(listOf("medico@clinica.com"), json.decodeFromString<List<Member>>(files.getValue("equipo.json")).map { it.email })
        val patients = json.decodeFromString<List<ExportedPatient>>(files.getValue("pacientes.json"))
        assertEquals(listOf("1700000001", "1700000002"), patients.map { it.patient.document })
        assertEquals("0991234567", patients[0].patient.phone)
        assertEquals("Penicilina, látex", patients[0].patient.allergies) // R-14: joined from patient_clinical
        assertEquals(listOf(null, true), patients.map { p -> p.deletedAt?.let { it > 0 } })
        // A16 (R-02): every document each patient had, tied to its uid.
        val documents = json.decodeFromString<List<ExportedPatientDocument>>(files.getValue("documentos-pacientes.json"))
        assertEquals(patients.map { it.patient.uid to it.patient.document }, documents.map { it.patientUid to it.document })
        val version = json.decodeFromString<List<ExportedPatientVersion>>(files.getValue("versiones-pacientes.json")).single()
        assertEquals("admin@clinica.com", version.replacedBy)
        assertNull(json.decodeFromJsonElement<PatientSummary>(version.data).phone) // the version before the edit
        val clinical = json.decodeFromString<List<ExportedClinicalVersion>>(files.getValue("versiones-clinicas.json")).single()
        assertEquals("Penicilina", clinical.allergies)
        assertEquals("admin@clinica.com", clinical.replacedBy)
        assertTrue(files.getValue("LEEME.txt").contains("versiones-clinicas.json"))
        val consultations = json.decodeFromString<List<Consultation>>(files.getValue("consultas.json"))
        assertEquals(listOf("Tos", "Tos seca"), consultations.map { it.reason })
        assertEquals(consultations[1].id, consultations[0].replacedById)
        assertEquals("J06.9", consultations[0].diagnoses.single().code)
        val log = json.decodeFromString<AccessLog>(files.getValue("bitacora.json"))
        assertTrue(log.intact)
        assertTrue(AccessAction.CREATE in log.entries.map { it.action })
        // R-33, R-22 (A03): the clinic's chain, verifiable without the database.
        val chain = json.decodeFromString<List<AccessLogLine>>(files.getValue("bitacora-cadena.json"))
        assertEquals(log.entries.reversed(), chain.map { it.entry })
        assertTrue(chain.all { it.version in 2..3 && it.entry.clinicId == clinic.id })
        assertTrue(chainIntact(chain))
        assertFalse(chainIntact(chain.mapIndexed { i, l -> if (i == 0) l.copy(entry = l.entry.copy(email = "x@y.z")) else l }))
        assertTrue(files.getValue("LEEME.txt").contains("bitacora-cadena.json"))
        assertTrue(files.getValue("LEEME.txt").contains("consultas.json"))
        val exportedConsent = json.decodeFromString<List<Consent>>(files.getValue("consentimientos.json")).single()
        assertTrue(exportedConsent.hasAttachment)
        assertEquals(consent.id, json.decodeFromString<List<ConsentAttachment>>(files.getValue("consentimientos-adjuntos.json")).single().consentId)
        assertTrue(files.getValue("LEEME.txt").contains("consentimientos-adjuntos.json"))

        // R-22: the export itself is logged, by whom.
        val export = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first()
        assertEquals(AccessAction.EXPORT, export.action)
        assertEquals("admin@clinica.com", export.email)

        // A change after the export makes it stale again.
        admin.put("/clinics/${clinic.id}/patients/1700000001") { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0990000000")) }
        assertEquals(HttpStatusCode.Conflict, admin.terminate(clinic.id, "Norte").status)
        admin.get("/clinics/${clinic.id}/export")
        assertEquals(HttpStatusCode.BadRequest, admin.terminate(clinic.id, "Sur").status)

        assertEquals(HttpStatusCode.OK, admin.terminate(clinic.id, "Norte").status)
        assertEquals(emptyList(), admin.get("/clinics").body<List<Clinic>>())
        // Erased for real: no row of it is left, and the access log is still whole.
        transaction(db) {
            for (table in listOf("clinics", "branches", "members", "patients", "patient_documents", "patient_versions", "patient_clinical", "patient_clinical_versions", "consultations", "consultation_diagnoses", "consents", "consent_attachments")) {
                var count = -1
                exec("SELECT count(*) FROM $table") { rs -> rs.next(); count = rs.getInt(1) }
                assertEquals(0, count, table)
            }
        }
        assertTrue(verifyAccessLog(db))
    }

    @Test
    fun editingTheClinicAfterExportingNeedsAnotherExport() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        admin.get("/clinics/${clinic.id}/export")
        admin.put("/clinics/${clinic.id}") { contentType(ContentType.Application.Json); setBody(clinic.copy(name = "Sur")) }
        assertEquals(HttpStatusCode.Conflict, admin.terminate(clinic.id, "Sur").status)
    }

    /**
     * R-33, R-12: a consultation written from Sur on a patient of Norte (shared patients) keeps Sur's branch, and that
     * record is Norte's. Terminating Sur alone would have to rewrite it: 409, and nothing is erased.
     */
    @Test
    fun terminateRefusesWhenAnotherClinicReferencesItsBranches() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        suspend fun newClinic(c: Clinic) = admin.post("/clinics") { contentType(ContentType.Application.Json); setBody(c) }.body<Clinic>()
        val norte = newClinic(Clinic(name = "Norte", sharePatients = true, branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        val sur = newClinic(Clinic(name = "Sur", sharePatients = true, branches = listOf(Branch(name = "Matriz", address = "Av. 2"))))
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = norte.branches.single().id)
        admin.post("/clinics/${norte.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        val made = admin.post("/clinics/${sur.id}/patients/1700000001/consultations") {
            contentType(ContentType.Application.Json)
            setBody(Consultation(reason = "Tos", branchId = sur.branches.single().id))
        }
        assertEquals(HttpStatusCode.Created, made.status, made.bodyAsText())
        assertEquals(sur.branches.single().id, made.body<Consultation>().branchId)

        admin.get("/clinics/${sur.id}/export")
        val response = admin.terminate(sur.id, "Sur")
        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals(listOf("SHARED_RECORDS"), response.body<List<String>>())
        assertEquals(listOf("Norte", "Sur"), admin.get("/clinics").body<List<Clinic>>().map { it.name })
        assertEquals(HttpStatusCode.OK, admin.get("/clinics/${norte.id}/patients/1700000001/consultations").status)
    }

    /** A13: the logo is left out of `/clinics` answers, not out of the export (R-33); removing it needs another export. */
    @Test
    fun theExportKeepsTheLogoAndRemovingItNeedsAnotherExport() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val logo = Base64.encode(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0))
        val clinic = admin.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", logo = logo, branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val files = unzip(admin.get("/clinics/${clinic.id}/export").readRawBytes())
        assertEquals(logo, Json { ignoreUnknownKeys = true }.decodeFromString<ExportedClinic>(files.getValue("clinica.json")).clinic.logo)
        admin.delete("/clinics/${clinic.id}/logo")
        assertEquals(HttpStatusCode.Conflict, admin.terminate(clinic.id, "Norte").status)
    }

    /** R-41: one patient's data as JSON that reads back with core's types, logged as EXPORT, for the health chain only. */
    @Test
    fun exportsOnePatientAsJson() = testApplication {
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
        val other = ana.copy(firstName = "Luis", document = "1700000002")
        for (p in listOf(ana, other)) admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(p) }
        admin.put("/clinics/${clinic.id}/patients/1700000001") { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0991234567", allergies = "Látex")) }
        admin.post("/clinics/${clinic.id}/patients/1700000001/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Tos")) }
        admin.post("/clinics/${clinic.id}/patients/1700000002/consultations") { contentType(ContentType.Application.Json); setBody(Consultation(reason = "Fiebre")) }

        val url = "/clinics/${clinic.id}/patients/1700000001/export"
        assertEquals(HttpStatusCode.Forbidden, signUp("recepcion@clinica.com").get(url).status) // R-21
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get(url).status)
        assertEquals(HttpStatusCode.NotFound, admin.get("/clinics/${clinic.id}/patients/0000000000/export").status)

        val response = admin.get(url)
        assertEquals(HttpStatusCode.OK, response.status)
        val disposition = response.headers[HttpHeaders.ContentDisposition].orEmpty()
        assertTrue(Regex("""paciente-[0-9a-z]+\.json""").containsMatchIn(disposition), disposition) // like R-40
        val record = Json.decodeFromString<ExportedPatientRecord>(response.bodyAsText())
        assertEquals("0991234567", record.patient.patient.phone)
        assertEquals("Látex", record.patient.patient.allergies)
        // Only this patient's versions and consultations, not the other one's.
        assertNull(Json.decodeFromJsonElement<PatientSummary>(record.versions.single().data).phone)
        assertEquals("Penicilina", record.clinicalVersions.single().allergies)
        assertEquals(listOf("Tos"), record.consultations.map { it.reason })

        val logged = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.first() // R-22
        assertEquals(AccessAction.EXPORT, logged.action)
        assertEquals("1700000001", logged.document)
    }

    /**
     * C20 (R-22, R-33): the access log goes in the export, a read after it doesn't make it stale but comes back with the
     * termination (C37), and termination erases the clinic's lines but leaves the chain verifiable for another clinic
     * whose lines sat in between.
     */
    @Test
    fun terminationErasesTheClinicsAccessLogAndKeepsTheChainForOthers() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val other = signUp("otro@clinica.com")
        val norte = admin.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val sur = other.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Sur", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE)
        admin.post("/clinics/${norte.id}/patients") { contentType(ContentType.Application.Json); setBody(ana.copy(branchId = norte.branches.single().id)) }
        other.post("/clinics/${sur.id}/patients") { contentType(ContentType.Application.Json); setBody(ana.copy(branchId = sur.branches.single().id)) }
        admin.get("/clinics/${norte.id}/patients/1700000001")
        other.get("/clinics/${sur.id}/patients/1700000001")
        val surLog = other.get("/clinics/${sur.id}/access-log").body<AccessLog>()

        val files = unzip(admin.get("/clinics/${norte.id}/export").body<ByteArray>())
        assertEquals(1, Json.decodeFromString<AccessLog>(files.getValue("bitacora.json")).entries.count { it.action == AccessAction.READ })
        admin.get("/clinics/${norte.id}/patients/1700000001") // a read after the export: not a change (C37)
        val receipt = admin.terminate(norte.id, "Norte").also { assertEquals(HttpStatusCode.OK, it.status) }.body<TerminationReceipt>()
        assertEquals("Norte", receipt.clinic.name)
        assertEquals(listOf(AccessAction.READ), receipt.accessLogTail.map { it.action }) // it reaches the clinic here (C20)

        assertTrue(verifyAccessLog(db))
        assertEquals(surLog, other.get("/clinics/${sur.id}/access-log").body<AccessLog>())
        // Only the termination line is left of Norte, starting its chain again (A03).
        assertEquals(listOf(AccessAction.DELETE), accessLogOf(db, norte.id).entries.map { it.action })
    }

    /**
     * C06 (R-33): the account purge leaves no administrator, so it exports every clinic of the account first and keeps
     * the export, logged by [PURGED_BY]; terminating the clinic later erases that copy too.
     */
    @Test
    fun theAccountPurgeExportsItsClinicsFirst() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val norte = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = norte.branches.single().id)
        assertEquals(HttpStatusCode.Created, admin.post("/clinics/${norte.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }.status)
        admin.post("/auth/delete-account") { contentType(ContentType.Application.Json); setBody(PasswordConfirmation("secreto123")) }

        assertEquals(1, purgeClosedAccounts(db, System.currentTimeMillis() + 366.days.inWholeMilliseconds))
        val stored = transaction(db) { ClinicExports.selectAll().map { it[ClinicExports.clinicId] to it[ClinicExports.zip].bytes } }
        assertEquals(listOf(norte.id), stored.map { it.first })
        val files = unzip(stored.single().second)
        val json = Json { ignoreUnknownKeys = true }
        assertEquals("admin@clinica.com", json.decodeFromString<ExportedClinic>(files.getValue("clinica.json")).adminEmail)
        assertEquals(listOf("1700000001"), json.decodeFromString<List<ExportedPatient>>(files.getValue("pacientes.json")).map { it.patient.document })
        val export = accessLogOf(db, norte.id).entries.first()
        assertEquals(AccessAction.EXPORT to PURGED_BY, export.action to export.email)

        // Fresh enough to terminate (by an operator tool, once there is one), which erases the kept copy as well.
        assertIs<ExportService.Termination.Done>(ExportService(db).terminate(norte, "Norte", "operador"))
        assertEquals(0L, transaction(db) { ClinicExports.selectAll().count() })
    }

    /** R-33, R-22 (F6): the export carries the whole keyed chain and its anchors; content checks need the clinic key. */
    @Test
    fun exportCarriesTheWholeKeyedChainAndItsAnchors() {
        val key = ByteArray(32) { 5 }
        val db = testDatabase().also { setAccessLogKey(it, key) }
        val anchor = AccessLogAnchor(kotlin.io.path.createTempDirectory("anchor").toFile(), key)
        val id = transaction(db) { Clinics.insert { it[ownerEmail] = "a@b.c"; it[name] = "Norte"; it[createdAt] = 0 }[Clinics.id] }
        transaction(db) { repeat(250) { logAccess("a@b.c", id, "1700000001", AccessAction.READ, it.toLong()) } }
        anchor.write(db, id)
        val files = unzip(ExportService(db, anchor).export(Clinic(id = id, name = "Norte"), "a@b.c"))
        val chain = Json.decodeFromString<List<AccessLogLine>>(files.getValue("bitacora-cadena.json"))
        val log = Json.decodeFromString<AccessLog>(files.getValue("bitacora.json"))
        assertTrue(log.entries.size > 200 && log.intact && log.nextBefore == null) // not cut by paging
        assertTrue(chain.all { it.version == 3 } && chainIntact(chain))             // links only, without the key
        val tampered = chain.mapIndexed { i, l -> if (i == 0) l.copy(entry = l.entry.copy(email = "x@y.z")) else l }
        assertTrue(chainIntact(tampered))                                           // the tension: links can't see it
        assertFalse(chainIntact(tampered, key = clinicKey(key, id)))                // the clinic key does
        assertTrue(chainIntact(chain, key = clinicKey(key, id)))
        val anchors = Json.decodeFromString<List<Checkpoint>>(files.getValue("bitacora-anclas.json"))
        assertTrue(anchors.isNotEmpty() && anchors.all { it.clinicId == id && it.mac.length == 64 && it.intact })
        assertTrue(files.getValue("LEEME.txt").contains("bitacora-anclas.json"))
    }

    /** F9 (R-33, R-41): a patient's exam orders and results travel in both exports; terminating erases them. */
    private suspend fun ApplicationTestBuilder.clinicWithExams(): Triple<HttpClient, Clinic, ExamOrder> {
        val admin = signUp("admin@clinica.com")
        admin.completeProfile()
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        admin.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        val patient = "/clinics/${clinic.id}/patients/1700000001"
        val consultation = admin.postJson("$patient/consultations", Consultation(reason = "Control")).body<Consultation>()
        val order = admin.postJson("$patient/exam-orders", ExamOrder(consultation.id, items = listOf("Glucosa"), indication = "Control")).body<ExamOrder>()
        admin.postJson("$patient/exam-orders/${order.id}/result", ExamResult(java.util.Base64.getEncoder().encodeToString("%PDF-1.4 resultado".toByteArray())))
        admin.postJson("$patient/exam-orders", ExamOrder(0, status = ExamOrderStatus.ANULADA, replacesId = order.id))
        return Triple(admin, clinic, order)
    }

    @Test
    fun exportCarriesExamOrdersAndResults() = testApplication {
        application { module(testDatabase()) }
        val (admin, clinic, order) = clinicWithExams()
        val json = Json { ignoreUnknownKeys = true }
        val files = unzip(admin.get("/clinics/${clinic.id}/export").body<ByteArray>())
        assertEquals(listOf(order.id, order.id), json.decodeFromString<List<ExamOrder>>(files.getValue("examenes.json")).map { it.replacesId ?: it.id })
        val result = json.decodeFromString<List<ExportedExamResult>>(files.getValue("examenes-resultados.json")).single()
        assertEquals(order.id, result.orderId)
        assertEquals("%PDF-1.4 resultado", java.util.Base64.getDecoder().decode(result.result.data).decodeToString())
        assertTrue(files.getValue("LEEME.txt").contains("examenes-resultados.json"))
        val record = Json.decodeFromString<ExportedPatientRecord>(admin.get("/clinics/${clinic.id}/patients/1700000001/export").bodyAsText())
        assertEquals(2, record.examOrders.size)
        assertEquals(order.id, record.examResults.single().orderId)
    }

    @Test
    fun terminateErasesExamOrders() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val (admin, clinic, _) = clinicWithExams()
        admin.get("/clinics/${clinic.id}/export")
        assertEquals(HttpStatusCode.OK, admin.terminate(clinic.id, "Norte").status)
        transaction(db) {
            for (table in listOf("exam_orders", "exam_results")) {
                var count = -1
                exec("SELECT count(*) FROM $table") { rs -> rs.next(); count = rs.getInt(1) }
                assertEquals(0, count, table)
            }
        }
    }

    /** F8, R-33: the agenda travels in the export and goes with the clinic, without tripping on its foreign keys. */
    @Test
    fun terminateErasesAppointmentsAndExportCarriesThem() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val branch = clinic.branches.single().id
        val day = com.luminesway.infinityclinic.patients.today().plus(kotlinx.datetime.DatePeriod(days = 7))
        val hours = listOf(WorkingHours(branch, day.dayOfWeek, kotlinx.datetime.LocalTime(8, 0), kotlinx.datetime.LocalTime(9, 0)))
        admin.putJson("/clinics/${clinic.id}/schedules/admin@clinica.com", ProfessionalSchedule("admin@clinica.com", hours))
        admin.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = branch))
        val booked = admin.postJson("/clinics/${clinic.id}/appointments", Appointment(branch, "1700000001", "admin@clinica.com", day.atTime(8, 0), day.atTime(8, 20)))
        assertEquals(HttpStatusCode.Created, booked.status, booked.bodyAsText())
        val id = booked.body<Appointment>().id
        val files = unzip(admin.get("/clinics/${clinic.id}/export").readRawBytes())
        assertTrue("\"id\": $id" in files.getValue("citas.json"), files.getValue("citas.json"))
        assertTrue("08:00" in files.getValue("horarios.json"))
        assertTrue(files.getValue("LEEME.txt").contains("citas.json"))
        assertEquals(HttpStatusCode.OK, admin.terminate(clinic.id, "Norte").status)
        transaction(db) { assertTrue(Appointments.selectAll().where { Appointments.clinicId eq clinic.id }.empty()) }
    }
}
