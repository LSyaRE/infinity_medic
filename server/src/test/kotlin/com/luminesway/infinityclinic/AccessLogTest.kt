package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.MemberChange
import com.luminesway.infinityclinic.audit.accessLogOf
import com.luminesway.infinityclinic.audit.carryOverAccessLog
import com.luminesway.infinityclinic.audit.eraseAccessLogOf
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.logSyncPull
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER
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
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.*

/** R-22: opening a record and every write leave a line; altering a line is detected. */
class AccessLogTest {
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

    @Test
    fun openingARecordAndWritesAreLoggedAndTamperingIsDetected() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE)
        doc.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        doc.get("/clinics/${clinic.id}/patients") // the list is not a read of a record

        val opened = doc.get("/clinics/${clinic.id}/patients/1700000001")
        assertEquals(HttpStatusCode.OK, opened.status)
        assertEquals("Torres Ana", opened.body<PatientSummary>().fullName)
        assertEquals(HttpStatusCode.NotFound, doc.get("/clinics/${clinic.id}/patients/nadie").status)
        doc.delete("/clinics/${clinic.id}/patients/1700000001")
        doc.post("/clinics/${clinic.id}/patients/1700000001/restore")

        val log = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertEquals(
            listOf(AccessAction.RESTORE, AccessAction.DELETE, AccessAction.READ, AccessAction.CREATE),
            log.entries.map { it.action },
        )
        assertTrue(log.entries.all { it.email == "doc@clinica.com" && it.document == "1700000001" && it.clinicId == clinic.id })
        // Another account isn't the clinic's administrator.
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get("/clinics/${clinic.id}/access-log").status)

        assertTrue(verifyAccessLog(db))
        transaction(db) { exec("UPDATE access_log SET email = 'nadie@clinica.com' WHERE action = 'READ'") }
        assertFalse(verifyAccessLog(db))
        assertFalse(doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().intact)
    }

    @Test
    fun removingALineBreaksTheChain() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE))
        }
        repeat(2) { doc.get("/clinics/${clinic.id}/patients/1700000001") }
        assertTrue(verifyAccessLog(db))
        transaction(db) { exec("DELETE FROM access_log WHERE id = 2") }
        assertFalse(verifyAccessLog(db))
    }

    @Test
    fun aSaveThatChangesNothingIsNotLogged() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        val url = "/clinics/${clinic.id}/patients/1700000001"
        val ana = doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE))
        }.body<PatientSummary>()
        suspend fun updates() = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().entries.count { it.action == AccessAction.UPDATE }

        assertEquals(HttpStatusCode.OK, doc.put(url) { contentType(ContentType.Application.Json); setBody(ana) }.status)
        assertEquals(0, updates())
        doc.put(url) { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0991234567")) }
        assertEquals(1, updates())
        doc.put(url) { contentType(ContentType.Application.Json); setBody(ana.copy(phone = "0991234567", allergies = "Penicilina")) }
        assertEquals(2, updates()) // a clinical change alone counts too
    }

    @Test
    fun teamChangesAreLoggedWithWhoAndWhom() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        val branch = clinic.branches.single().id
        val nurse = Member("ana@clinica.com", Role.WORKER, branch, staffType = StaffType.RECEPCION)
        val members = "/clinics/${clinic.id}/members"
        val before = System.currentTimeMillis()
        doc.post(members) { contentType(ContentType.Application.Json); setBody(nurse) }
        doc.put("$members/ana@clinica.com") { contentType(ContentType.Application.Json); setBody(nurse) } // nothing changes
        doc.put("$members/ana@clinica.com") { contentType(ContentType.Application.Json); setBody(nurse.copy(staffType = StaffType.ENFERMERIA)) }
        doc.delete("$members/ana@clinica.com")

        val log = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertEquals(listOf(AccessAction.MEMBER_REMOVE, AccessAction.MEMBER_UPDATE, AccessAction.MEMBER_ADD), log.entries.map { it.action })
        assertTrue(log.entries.all { it.email == "doc@clinica.com" && it.member == "ana@clinica.com" && it.document == "" && it.at >= before })
        // C19, R-21: what they were given; on an edit only what changed, with its old value.
        assertEquals(
            listOf(null, MemberChange(staffType = StaffType.ENFERMERIA, oldStaffType = StaffType.RECEPCION), MemberChange(Role.WORKER, "Centro", StaffType.RECEPCION)),
            log.entries.map { it.change },
        )
        transaction(db) { exec("UPDATE access_log SET member_change = REPLACE(member_change, 'ENFERMERIA', 'MEDICINA')") }
        assertFalse(verifyAccessLog(db)) // the change is part of the hash
        transaction(db) { exec("UPDATE access_log SET member_change = REPLACE(member_change, 'MEDICINA', 'ENFERMERIA')") }
        assertTrue(verifyAccessLog(db))
        transaction(db) { exec("UPDATE access_log SET member = 'otro@clinica.com' WHERE action = 'MEMBER_UPDATE'") }
        assertFalse(verifyAccessLog(db)) // the member is part of the hash
    }

    /** R-33, R-22 (C20): erasing a terminated clinic's lines relinks the chain, but never hides an earlier tampering. */
    @Test
    fun erasingAClinicsLinesKeepsTheOthersVerifiableAndTamperingVisible() {
        fun logWith(tamper: Boolean) = testDatabase().also { db ->
            transaction(db) {
                for ((clinic, document) in listOf(1L to "a1", 2L to "b1", 1L to "a2", 2L to "b2", 2L to "b3")) {
                    logAccess("doc@clinica.com", clinic, document, AccessAction.READ)
                }
                if (tamper) exec("UPDATE access_log SET email = 'nadie@clinica.com' WHERE document = 'b3'")
                eraseAccessLogOf(1)
            }
        }
        val clean = logWith(tamper = false)
        assertTrue(verifyAccessLog(clean))
        assertEquals(listOf("b3", "b2", "b1"), accessLogOf(clean, 2).entries.map { it.document })
        assertEquals(emptyList(), accessLogOf(clean, 1).entries)
        assertFalse(verifyAccessLog(logWith(tamper = true)))
    }

    /**
     * C28 (R-22, R-33): a termination after the backup relinks the lines it keeps, so their hashes change; carrying the
     * log over matches them by content and doesn't append them twice, nor logs a RESTORE for the terminated clinic.
     */
    @Test
    fun carryingOverRelinkedLinesDoesNotDuplicateThem() {
        val backup = testDatabase()
        val current = testDatabase()
        for (db in listOf(backup, current)) transaction(db) {
            logAccess("doc@clinica.com", 1, "a1", AccessAction.CREATE, 1)
            logAccess("doc@clinica.com", 2, "b1", AccessAction.CREATE, 2)
        }
        transaction(current) {
            logAccess("doc@clinica.com", 2, "b1", AccessAction.READ, 3)
            eraseAccessLogOf(1)
            logAccess("doc@clinica.com", 1, "", AccessAction.DELETE, 4)
        }
        carryOverAccessLog(backup, transaction(current) { AccessLogTable.selectAll().toList() }, "admin@clinica.com", at = 5)
        val lines = transaction(backup) {
            AccessLogTable.selectAll().orderBy(AccessLogTable.id).map { it[AccessLogTable.clinicId] to it[AccessLogTable.action] }
        }
        assertEquals(listOf(1L to "CREATE", 2L to "CREATE", 2L to "READ", 1L to "DELETE", 2L to "RESTORE"), lines)
        assertTrue(verifyAccessLog(backup))
    }

    /** R-22 (A02): a sync listing leaves one SYNC_PULL per account, clinic, patient and Ecuador day. */
    @Test
    fun syncPullsAreLoggedOncePerAccountPatientAndDay() {
        val db = testDatabase()
        val day1 = java.time.LocalDate.of(2026, 12, 9).atTime(10, 0).atZone(java.time.ZoneId.of("America/Guayaquil")).toInstant().toEpochMilli()
        val day2 = day1 + 24 * 3_600_000L
        transaction(db) {
            logSyncPull("doc@clinica.com", 1, "1700000001", day1)
            logSyncPull("doc@clinica.com", 1, "1700000001", day1 + 3_600_000) // same day: nothing
            logSyncPull("ana@clinica.com", 1, "1700000001", day1)              // another account
            logSyncPull("doc@clinica.com", 1, "1700000002", day1)              // another patient
            logSyncPull("doc@clinica.com", 1, "1700000001", day2)              // next day
        }
        val lines = transaction(db) { AccessLogTable.selectAll().map { it[AccessLogTable.action] } }
        assertEquals(List(4) { "SYNC_PULL" }, lines)
        assertTrue(verifyAccessLog(db))
    }

    /** A02: a database from before the index gets it when opened. */
    @Test
    fun oldDatabasesGetTheSyncPullIndex() {
        val file = File.createTempFile("clinic-test", ".db").apply { deleteOnExit() }
        transaction(connectDatabase(file.path)) { exec("DROP INDEX IF EXISTS access_log_clinic_document_at") }
        val db = connectDatabase(file.path)
        val found = transaction(db) {
            exec("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'access_log_clinic_document_at'") { it.next() } ?: false
        }
        assertTrue(found)
    }

    /** R-22 (A02): the sync's listings leave one SYNC_PULL a day, by whoever syncs; a person's listings, a READ each. */
    @Test
    fun syncListingsAreDedupedAndHumanOnesAreNot() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") {
            contentType(ContentType.Application.Json)
            setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/members") {
            contentType(ContentType.Application.Json)
            setBody(Member("ana@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.ENFERMERIA))
        }
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        }
        val nurse = signUp("ana@clinica.com")
        val base = "/clinics/${clinic.id}/patients/1700000001"
        val lists = listOf("consultations", "prescriptions", "rest-certificates", "consents")
        repeat(2) { for (l in lists) assertEquals(HttpStatusCode.OK, doc.get("$base/$l") { header(SYNC_PULL_HEADER, "1") }.status) }
        repeat(2) { for (l in lists) assertEquals(HttpStatusCode.OK, nurse.get("$base/$l") { header(SYNC_PULL_HEADER, "1") }.status) }
        doc.get("$base/consultations"); doc.get("$base/consultations")

        val entries = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().also { assertTrue(it.intact) }.entries
        assertEquals(setOf("doc@clinica.com", "ana@clinica.com"), entries.filter { it.action == AccessAction.SYNC_PULL }.map { it.email }.toSet())
        assertEquals(2, entries.count { it.action == AccessAction.SYNC_PULL })
        assertEquals(2, entries.count { it.action == AccessAction.READ })
    }
}
