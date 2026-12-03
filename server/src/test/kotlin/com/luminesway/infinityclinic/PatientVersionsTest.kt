package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.PatientVersion
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*

/** R-12: a patient's replaced versions can be read, with who replaced them (R-11), within what R-21 lets each one see. */
class PatientVersionsTest {
    private suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient {
        val token = createClient { install(ContentNegotiation) { json() } }.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, "secreto123"))
        }.body<AuthResponse>().token
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest { bearerAuth(token) }
        }
    }

    @Test
    fun twoEditsGiveTwoVersionsNewestFirstWithTheirAuthorClinicalOnesOnlyForTheHealthChain() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "medico@clinica.com" to StaffType.MEDICINA)) {
            admin.post("/clinics/${clinic.id}/members") {
                contentType(ContentType.Application.Json)
                setBody(Member(email, Role.WORKER, clinic.branches.single().id, staffType = type))
            }
        }
        val ana = PatientSummary(
            firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1),
            sex = Sex.FEMALE, allergies = "Penicilina", branchId = clinic.branches.single().id,
        )
        admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        val path = "/clinics/${clinic.id}/patients/1700000001"
        admin.put(path) { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0999999999")) }
        val doctor = signUp("medico@clinica.com")
        doctor.put(path) { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0999999999", middleName = "María", allergies = "Látex")) }

        val seen = doctor.get("$path/versions").body<List<PatientVersion>>()
        val identification = seen.filterNot { it.clinical }
        assertEquals(listOf(2 to "medico@clinica.com", 1 to "admin@clinica.com"), identification.map { it.version to it.replacedBy })
        assertEquals(listOf("0999999999", null), identification.map { it.data.phone })
        assertTrue(identification[0].replacedAt >= identification[1].replacedAt)
        val clinical = seen.single { it.clinical }
        assertEquals(Triple(1, "Penicilina", "medico@clinica.com"), Triple(clinical.version, clinical.data.allergies, clinical.replacedBy))

        // R-21: reception gets the identification versions only, and no clinical value in them.
        val reception = signUp("recepcion@clinica.com")
        val forReception = reception.get("$path/versions").body<List<PatientVersion>>()
        assertEquals(listOf(2, 1), forReception.map { it.version })
        assertTrue(forReception.none { it.clinical || it.data.hasClinical })

        assertEquals(HttpStatusCode.NotFound, doctor.get("/clinics/${clinic.id}/patients/nadie/versions").status)
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get("$path/versions").status)

        // R-22: each read of the history is logged as a READ of the record, by whoever read it.
        val reads = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.filter { it.action == AccessAction.READ }
        assertEquals(listOf("recepcion@clinica.com", "medico@clinica.com"), reads.map { it.email })
    }

    /** C02: marking the catastrophic disease once adds one history entry, the clinical one; no identical identification copy. */
    @Test
    fun oneChangedFieldGivesExactlyOneVersion() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        // With and without clinical data at creation: the demo's patient (03/12/2026) and an empty one.
        for ((document, allergies) in listOf("1700000001" to null, "1700000002" to "Penicilina")) {
            val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = document, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, allergies = allergies, branchId = clinic.branches.single().id)
            val path = "/clinics/${clinic.id}/patients/$document"
            admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
            val stored = admin.get(path).body<PatientSummary>()

            // The ⋮ «Mark catastrophic disease»: one PUT changing one clinical field gives one clinical version.
            admin.put(path) { contentType(ContentType.Application.Json); setBody(stored.copy(catastrophic = true)) }
            val afterClinical = admin.get("$path/versions").body<List<PatientVersion>>()
            assertEquals(listOf(true to false), afterClinical.map { it.clinical to it.data.catastrophic }, document)

            // One identification field: one identification version.
            admin.put(path) { contentType(ContentType.Application.Json); setBody(stored.copy(catastrophic = true, phone = "0999999999")) }
            val afterPhone = admin.get("$path/versions").body<List<PatientVersion>>()
            assertEquals(listOf(false, true), afterPhone.map { it.clinical }, document)
            assertNull(afterPhone[0].data.phone)
        }
    }

    /** C01: what the edit form sends (all its steps but health, from reception) leaves the previous version behind. */
    @Test
    fun editingAPatientFromReceptionKeepsThePreviousVersionAndTheClinicalData() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        admin.post("/clinics/${clinic.id}/members") {
            contentType(ContentType.Application.Json)
            setBody(Member("recepcion@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.RECEPCION))
        }
        val path = "/clinics/${clinic.id}/patients/1700000001"
        admin.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(
                firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1),
                sex = Sex.FEMALE, phone = "0991111111", allergies = "Penicilina", branchId = clinic.branches.single().id,
            ))
        }
        val reception = signUp("recepcion@clinica.com")
        val seen = reception.get(path).body<PatientSummary>()
        val edited = seen.copy(
            secondSurname = "Pérez", phone = "0992222222", address = "Av. 2", emergencyName = "Luis Torres",
            emergencyRelation = "Hermano", emergencyPhone = "0993333333",
        )
        assertEquals(HttpStatusCode.OK, reception.put(path) { contentType(ContentType.Application.Json); setBody(edited) }.status)

        val versions = admin.get("$path/versions").body<List<PatientVersion>>()
        val previous = versions.single()
        assertEquals(1 to "recepcion@clinica.com", previous.version to previous.replacedBy)
        assertEquals(Triple("0991111111", null, null), Triple(previous.data.phone, previous.data.secondSurname, previous.data.emergencyName))
        val now = admin.get(path).body<PatientSummary>()
        assertEquals(Triple("0992222222", "Pérez", "Luis Torres"), Triple(now.phone, now.secondSurname, now.emergencyName))
        assertEquals("Penicilina", now.allergies) // R-21: the step reception didn't see stays as it was
    }

    @Test
    fun versionsFromBeforeTheNameSplitAndTheClinicalSplitStillRead() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        admin.post("/clinics/${clinic.id}/members") {
            contentType(ContentType.Application.Json)
            setBody(Member("recepcion@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.RECEPCION))
        }
        admin.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        }
        // Rows as older servers wrote them: one "name" (before R-01), then clinical fields inside (before R-14).
        transaction(db) {
            for ((version, data) in listOf(
                1 to """{"name":"Ana Torres","document":"1700000001","birthDate":"1990-01-01"}""",
                2 to """{"firstSurname":"Torres","firstName":"Ana","document":"1700000001","birthDate":"1990-01-01","allergies":"Polen","bloodType":"O+"}""",
            )) {
                PatientVersions.insert {
                    it[clinicId] = clinic.id
                    it[document] = "1700000001"
                    it[PatientVersions.version] = version
                    it[PatientVersions.data] = data
                    it[replacedBy] = "antes@clinica.com"
                    it[replacedAt] = version * 1000L
                }
            }
        }
        val versions = admin.get("/clinics/${clinic.id}/patients/1700000001/versions").body<List<PatientVersion>>()
        assertEquals(listOf(2, 1), versions.map { it.version })
        assertEquals("Polen", versions[0].data.allergies) // the administrator is in the health chain
        val oldName = versions[1].data
        assertEquals(Triple("", "Ana Torres", true), Triple(oldName.firstSurname, oldName.firstName, oldName.nameNeedsReview))
        // R-21: the clinical values inside an old row are hidden from reception like any others.
        val forReception = signUp("recepcion@clinica.com").get("/clinics/${clinic.id}/patients/1700000001/versions").body<List<PatientVersion>>()
        assertEquals(listOf(2, 1), forReception.map { it.version })
        assertTrue(forReception.none { it.data.hasClinical })
    }

    /** R-32 with R-12: after an erasure request no version, old-format ones included, gives the contact back. */
    @Test
    fun noVersionShowsTheContactAfterAnErasureRequest() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val ana = PatientSummary(
            firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE,
            branchId = clinic.branches.single().id, phone = "0991111111", email = "ana@correo.com", address = "Calle 1",
            emergencyName = "Luis Torres", emergencyRelation = "Hermano", emergencyPhone = "0992222222", allergies = "Penicilina",
        )
        val path = "/clinics/${clinic.id}/patients/1700000001"
        admin.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        admin.put(path) { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0993333333", allergies = "Látex")) }
        // A row as a server from before R-01 wrote it, contact inside: storedVersion must not bring it back either.
        transaction(db) {
            PatientVersions.insert {
                it[clinicId] = clinic.id
                it[document] = "1700000001"
                it[PatientVersions.version] = 0
                it[PatientVersions.data] = """{"name":"Ana Torres","document":"1700000001","birthDate":"1990-01-01","phone":"0994444444","emergencyName":"Luis Torres"}"""
                it[replacedBy] = "antes@clinica.com"
                it[replacedAt] = 1000L
            }
        }
        assertEquals(HttpStatusCode.OK, admin.post("$path/erase-contact").status)

        val response = admin.get("$path/versions")
        val versions = response.body<List<PatientVersion>>()
        assertEquals(listOf(1, 1, 0), versions.map { it.version }) // identification 1, clinical 1, the old row: none lost
        for (v in versions) assertEquals(v.data.withoutContact(), v.data, v.toString())
        val text = response.bodyAsText()
        for (value in listOf("0991111111", "0992222222", "0993333333", "0994444444", "ana@correo.com", "Calle 1", "Luis Torres", "Hermano")) {
            assertFalse(value in text, text)
        }
        // Nor the live patient, the history's newest entry.
        val current = admin.get(path).body<PatientSummary>()
        assertEquals(current.withoutContact(), current)
    }
}
