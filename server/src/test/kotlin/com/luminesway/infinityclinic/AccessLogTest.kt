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
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.hashOf
import com.luminesway.infinityclinic.audit.setAccessLogKey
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
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.io.File
import kotlin.test.*

/** R-22: opening a record and every write leave a line; altering a line is detected. */
class AccessLogTest {

    @Test
    fun openingARecordAndWritesAreLoggedAndTamperingIsDetected() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)
        doc.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        doc.get("/clinics/${clinic.id}/patients") // the list is logged too, as a LIST of no one's record (F1 T5)

        val opened = doc.get("/clinics/${clinic.id}/patients/1700000001")
        assertEquals(HttpStatusCode.OK, opened.status)
        assertEquals("Torres Ana", opened.body<PatientSummary>().fullName)
        assertEquals(HttpStatusCode.NotFound, doc.get("/clinics/${clinic.id}/patients/nadie").status)
        doc.delete("/clinics/${clinic.id}/patients/1700000001")
        doc.post("/clinics/${clinic.id}/patients/1700000001/restore")

        val log = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertEquals(
            listOf(AccessAction.RESTORE, AccessAction.DELETE, AccessAction.READ, AccessAction.LIST, AccessAction.CREATE),
            log.entries.map { it.action },
        )
        assertTrue(log.entries.all { it.email == "doc@clinica.com" && it.clinicId == clinic.id })
        assertTrue(log.entries.all { it.document == if (it.action == AccessAction.LIST) "" else "1700000001" })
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
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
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
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val url = "/clinics/${clinic.id}/patients/1700000001"
        val ana = doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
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

    /** R-22 (A03): each clinic has its own chain, from "", and its head follows its newest line. */
    @Test
    fun linesChainPerClinic() {
        val db = testDatabase()
        transaction(db) { for ((c, d) in listOf(1L to "a1", 2L to "b1", 1L to "a2")) logAccess("doc@clinica.com", c, d, AccessAction.READ) }
        val rows = transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }
        assertEquals(listOf(2, 2, 2), rows.map { it[AccessLogTable.hashVersion] })
        assertEquals("", rows[0][AccessLogTable.prevHash])
        assertEquals("", rows[1][AccessLogTable.prevHash])                           // clinic 2 starts its own chain
        assertEquals(rows[0][AccessLogTable.hash], rows[2][AccessLogTable.prevHash]) // a2 follows a1, not b1
        assertTrue(verifyAccessLog(db))
        for (c in 1L..3L) assertTrue(verifyAccessLog(db, c))
        val head = { c: Long -> transaction(db) { AccessLogHeads.selectAll().where { AccessLogHeads.clinicId eq c }.single()[AccessLogHeads.lastHash] } }
        assertEquals(rows[2][AccessLogTable.hash], head(1))
        val before = head(2)
        transaction(db) { logAccess("doc@clinica.com", 1, "a3", AccessAction.READ) }
        assertEquals(before, head(2)) // writing in one clinic never touches another's head
    }

    /** R-22 (A03): removing a clinic's newest line is seen, because its head no longer matches. */
    @Test
    fun removingTheNewestLineIsDetectedByTheHead() {
        val db = testDatabase()
        transaction(db) { repeat(2) { logAccess("doc@clinica.com", 1, "a$it", AccessAction.READ) } }
        assertTrue(verifyAccessLog(db, 1))
        transaction(db) { exec("DELETE FROM access_log WHERE document = 'a1'") }
        assertFalse(verifyAccessLog(db, 1))
    }

    /** R-33, R-22 (A03): terminating clinic 1 changes no row of the others; tampering in 2 doesn't touch 3's verdict. */
    @Test
    fun terminatingAClinicLeavesTheOtherChainsUntouched() {
        val db = testDatabase()
        transaction(db) { for ((c, d) in listOf(1L to "a1", 2L to "b1", 3L to "c1", 1L to "a2", 2L to "b2")) logAccess("doc@clinica.com", c, d, AccessAction.READ) }
        val others = { transaction(db) { AccessLogTable.selectAll().where { AccessLogTable.clinicId neq 1L }.orderBy(AccessLogTable.id).map { Triple(it[AccessLogTable.id], it[AccessLogTable.prevHash], it[AccessLogTable.hash]) } } }
        val before = others()
        transaction(db) { eraseAccessLogOf(1); logAccess("admin@clinica.com", 1, "", AccessAction.DELETE) }
        assertEquals(before, others())
        assertTrue(verifyAccessLog(db))
        assertEquals(listOf(""), accessLogOf(db, 1).entries.map { it.document })
        assertEquals(listOf("b2", "b1"), accessLogOf(db, 2).entries.map { it.document })
        transaction(db) { exec("UPDATE access_log SET email = 'nadie@clinica.com' WHERE document = 'b1'") }
        assertFalse(verifyAccessLog(db, 2))
        assertTrue(verifyAccessLog(db, 3))
        assertFalse(verifyAccessLog(db))
    }

    /**
     * C28 (R-22, R-33): a termination after the backup doesn't make carrying the log over append the kept lines twice,
     * nor log a RESTORE for the terminated clinic.
     */
    @Test
    fun carryingOverAfterATerminationDoesNotDuplicateLines() {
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

    /** R-22 (F6): the log is served newest first in pages, with a cursor to the next one. */
    @Test
    fun pagesComeNewestFirstWithACursor() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>()
        val id = clinic.id
        val docs = (1..5).map { "170000000$it" }
        for (d in docs) doc.post("/clinics/$id/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = d, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        }
        for (d in docs) doc.get("/clinics/$id/patients/$d")
        val first = doc.get("/clinics/$id/access-log?limit=2").body<AccessLog>()
        assertEquals(listOf("1700000005", "1700000004"), first.entries.map { it.document })
        assertTrue(first.intact)
        val second = doc.get("/clinics/$id/access-log?limit=2&before=${first.nextBefore}").body<AccessLog>()
        assertEquals(listOf("1700000003", "1700000002"), second.entries.map { it.document })
        assertEquals(HttpStatusCode.BadRequest, doc.get("/clinics/$id/access-log?before=abc").status)
        assertEquals(HttpStatusCode.BadRequest, doc.get("/clinics/$id/access-log?limit=x").status)
        val all = doc.get("/clinics/$id/access-log?limit=5000").body<AccessLog>() // clamped to 500
        assertNull(all.nextBefore)
        assertEquals(10, all.entries.size)
        assertEquals(1, doc.get("/clinics/$id/access-log?limit=0").body<AccessLog>().entries.size) // clamped to 1
    }

    /** R-22 (F6): a broken checkpoint keeps its clinic not intact even if the lines after it verify; others stay intact. */
    @Test
    fun aBrokenCheckpointKeepsTheClinicMarkedNotIntact() {
        val db = testDatabase(); setAccessLogKey(db, key)
        val anchor = AccessLogAnchor(kotlin.io.path.createTempDirectory("anchor").toFile(), key)
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ); logAccess("a@x.com", 2, "1700000002", AccessAction.READ) }
        anchor.writeAsIs(db, 1, intact = false)
        anchor.write(db, 2)
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
        assertFalse(accessLogOf(db, 1, anchor).intact)
        assertTrue(accessLogOf(db, 1).intact) // the chain alone verifies
        assertTrue(accessLogOf(db, 2, anchor).intact)
    }

    private val key = ByteArray(32) { 7 }

    /** R-22 (F6): unkeyed (v2) lines keep their hashes and verify; new ones are keyed (v3). */
    @Test
    fun perClinicLinesStillVerifyOnceKeyed() {
        val db = testDatabase()
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } // v2, no key yet
        setAccessLogKey(db, key)
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.UPDATE) } // v3
        assertTrue(verifyAccessLog(db)); assertTrue(verifyAccessLog(db, 1))
        assertEquals(listOf(2, 3), transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).map { it[AccessLogTable.hashVersion] } })
    }

    /** Recomputes every hash of [clinicId] as plain SHA-256 (v2), head included, after changing line [line]'s email. */
    private fun rechainAsV2(clinicId: Long, line: Int) {
        var prev = ""
        AccessLogTable.selectAll().where { AccessLogTable.clinicId eq clinicId }.orderBy(AccessLogTable.id).toList().forEachIndexed { i, r ->
            val email = if (i + 1 == line) "nadie@x.com" else r[AccessLogTable.email]
            val e = AccessEntry(r[AccessLogTable.at], email, clinicId, r[AccessLogTable.document], AccessAction.valueOf(r[AccessLogTable.action]))
            val h = hashOf(prev, e)
            val p = prev
            AccessLogTable.update({ AccessLogTable.id eq r[AccessLogTable.id] }) {
                it[AccessLogTable.email] = email; it[hashVersion] = 2; it[prevHash] = p; it[hash] = h
            }
            prev = h
        }
        AccessLogHeads.update({ AccessLogHeads.clinicId eq clinicId }) { it[lastHash] = prev }
    }

    /** R-22 (F6): whoever can write the database but lacks the key can't redo a clinic's chain. */
    @Test
    fun rewritingAClinicChainWithoutTheKeyIsDetected() {
        val db = testDatabase(); setAccessLogKey(db, key)
        transaction(db) { logAccess("a@x.com", 2, "1700000002", AccessAction.READ) }
        transaction(db) { repeat(3) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        transaction(db) { rechainAsV2(1, 2) }
        // Each hash matches its text again, but v2 lines after a v3 one are a rewrite (a rewrite of the whole table
        // as v2 is the anchor's to catch, see AccessLogAnchorTest)...
        assertFalse(verifyAccessLog(db, 1))
        // ...and calling them v3 doesn't pass the HMAC.
        transaction(db) { exec("UPDATE access_log SET hash_version = 3") }
        assertFalse(verifyAccessLog(db, 1))
    }

    /** R-22 (F6): a keyed log read without its key is not intact, and doesn't crash. */
    @Test
    fun keyedLogWithoutTheKeyIsNotIntact() {
        val db = testDatabase(); setAccessLogKey(db, key)
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
        setAccessLogKey(db, null)
        assertFalse(verifyAccessLog(db, 1))
        assertFalse(accessLogOf(db, 1).intact)
    }

    /** R-22 (F6): lines never drop back to v2 unnoticed, in that clinic or any other. */
    @Test
    fun aDowngradeIsCaught() {
        val db = testDatabase(); setAccessLogKey(db, key)
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
        setAccessLogKey(db, null)
        transaction(db) { logAccess("a@x.com", 2, "1700000002", AccessAction.READ) } // v2 after a v3
        setAccessLogKey(db, key)
        assertFalse(verifyAccessLog(db, 2))
        assertFalse(verifyAccessLog(db))
    }

    /** R-33, R-22 (A03 + F6): terminating clinic 1 touches no keyed row of the others. */
    @Test
    fun terminatingAClinicLeavesTheOtherKeyedChainsUntouched() {
        val db = testDatabase(); setAccessLogKey(db, key)
        transaction(db) { for ((c, d) in listOf(1L to "a1", 2L to "b1", 3L to "c1", 1L to "a2", 2L to "b2")) logAccess("doc@clinica.com", c, d, AccessAction.READ) }
        val others = { transaction(db) { AccessLogTable.selectAll().where { AccessLogTable.clinicId neq 1L }.orderBy(AccessLogTable.id).map { Triple(it[AccessLogTable.id], it[AccessLogTable.prevHash], it[AccessLogTable.hash]) } } }
        val before = others()
        transaction(db) { eraseAccessLogOf(1); logAccess("admin@clinica.com", 1, "", AccessAction.DELETE) }
        assertEquals(before, others())
        assertTrue(verifyAccessLog(db))
        assertTrue(transaction(db) { AccessLogTable.selectAll().all { it[AccessLogTable.hashVersion] == 3 } })
    }

    /** R-22 (F1 + F6): listing the patients leaves a keyed LIST line of that clinic. */
    @Test
    fun listingPatientsLeavesAKeyedLine() = testApplication {
        val db = testDatabase()
        application { module(db, accessLogKey = key) }
        val doc = signUp("doc@clinica.com")
        val id = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))) }.body<Clinic>().id
        doc.get("/clinics/$id/patients")
        val log = doc.get("/clinics/$id/access-log").body<AccessLog>()
        assertEquals(AccessAction.LIST, log.entries.first().action)
        assertEquals("", log.entries.first().document)
        assertTrue(log.intact)
        assertEquals(3, transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id, org.jetbrains.exposed.v1.core.SortOrder.DESC).first()[AccessLogTable.hashVersion] })
    }

    /** R-22 (A02 + F6): the sync's daily SYNC_PULL is keyed and deduplicated without breaking the chain. */
    @Test
    fun syncPullsAreKeyedAndOncePerPatientAndDay() {
        val db = testDatabase(); setAccessLogKey(db, key)
        transaction(db) { repeat(2) { logSyncPull("doc@clinica.com", 1, "1700000001", at = 1_765_300_000_000) } }
        val rows = transaction(db) { AccessLogTable.selectAll().toList() }
        assertEquals(listOf("SYNC_PULL" to 3), rows.map { it[AccessLogTable.action] to it[AccessLogTable.hashVersion] })
        assertTrue(verifyAccessLog(db, 1))
    }

    /** F6: two servers in one process (desktop sync tests) don't share a key. */
    @Test
    fun keysArePerDatabase() {
        val keyed = testDatabase(); val plain = testDatabase(); setAccessLogKey(keyed, key)
        for (db in listOf(keyed, plain)) transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) }
        assertEquals(3, transaction(keyed) { AccessLogTable.selectAll().single()[AccessLogTable.hashVersion] })
        assertEquals(2, transaction(plain) { AccessLogTable.selectAll().single()[AccessLogTable.hashVersion] })
    }
}
