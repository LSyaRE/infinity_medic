package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.audit.hashOf
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.audit.verifyAccessLogs
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportService
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** R-22 (F6): per-clinic checkpoints outside the database catch what the chain alone can't. */
class AccessLogAnchorTest {
    private val key = ByteArray(32) { 7 }
    private fun tempDir() = createTempDirectory("anchor-test").toFile().apply { deleteOnExit() }
    private fun keyedDb() = testDatabase().also { setAccessLogKey(it, key) }

    @Test
    fun deletingTheNewestLinesIsCaughtByTheAnchor() {
        val db = keyedDb(); val anchor = AccessLogAnchor(tempDir(), key)
        transaction(db) { repeat(5) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        val cp = anchor.write(db, 1)!!
        assertTrue(cp.intact)
        transaction(db) { // drop the last 2 lines and move the head back
            val kept = AccessLogTable.selectAll().orderBy(AccessLogTable.id).take(3)
            AccessLogTable.deleteWhere { AccessLogTable.id greater kept.last()[AccessLogTable.id] }
            AccessLogHeads.update({ AccessLogHeads.clinicId eq 1L }) { it[lastHash] = kept.last()[AccessLogTable.hash] }
        }
        assertTrue(verifyAccessLog(db, 1))              // the chain alone can't tell
        assertFalse(verifyAccessLog(db, 1, since = cp)) // the anchor can
        assertFalse(anchor.write(db, 1)!!.intact)
    }

    /** A rewrite of the whole table as plain SHA-256 (no v3 left to break the version rule) misses the checkpoint. */
    @Test
    fun rewritingTheWholeLogAsV2IsCaughtByTheAnchor() {
        val db = keyedDb(); val anchor = AccessLogAnchor(tempDir(), key)
        transaction(db) { repeat(2) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        val cp = anchor.write(db, 1)!!
        transaction(db) {
            var prev = ""
            AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList().forEach { r ->
                val e = AccessEntry(r[AccessLogTable.at], "nadie@x.com", 1, r[AccessLogTable.document], AccessAction.READ)
                val h = hashOf(prev, e); val p = prev
                AccessLogTable.update({ AccessLogTable.id eq r[AccessLogTable.id] }) { it[email] = "nadie@x.com"; it[hashVersion] = 2; it[prevHash] = p; it[hash] = h }
                prev = h
            }
            AccessLogHeads.update({ AccessLogHeads.clinicId eq 1L }) { it[lastHash] = prev }
        }
        assertTrue(verifyAccessLog(db, 1))
        assertFalse(verifyAccessLog(db, 1, since = cp))
    }

    @Test
    fun aForgedAnchorLineIsNotTrusted() {
        val db = keyedDb(); val dir = tempDir(); val anchor = AccessLogAnchor(dir, key)
        transaction(db) { repeat(3) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        val cp = anchor.write(db, 1)!!
        File(dir, "access-log-anchor.txt").appendText("1;${cp.lastId};${cp.hash};${cp.at + 1};ok;\n")
        assertFalse(anchor.latest(1)!!.intact)
        assertEquals(2, anchor.all(1).size)
        assertTrue(anchor.all(1).first().intact)
    }

    @Test
    fun restoreWritesAFreshCheckpoint() {
        val root = tempDir(); val dbKey = "44".repeat(32)
        val path = File(root, "clinic.db").path
        val logKey = deriveAccessLogKey(dbKey)
        val db = connectDatabase(path, dbKey).also { setAccessLogKey(it, logKey) }
        transaction(db) { Clinics.insert { it[ownerEmail] = "a@b.c"; it[name] = "C"; it[createdAt] = 0 } }
        transaction(db) { logAccess("a@b.c", 1, "0102030405", AccessAction.CREATE, 1) }
        val anchor = AccessLogAnchor(File(root, "anchor"), logKey)
        val backups = LocalBackups(path, dbKey, File(root, "backups"), anchor = anchor)
        val backup = backups.backUp().file!!
        transaction(db) { repeat(3) { logAccess("a@b.c", 1, "0102030405", AccessAction.READ, 2L + it) } }
        val before = anchor.write(db, 1, now = 10)!!
        backups.restoreOnNextStart(backup, "admin@b.c")
        backups.applyPendingRestore()
        val restored = connectDatabase(path, dbKey).also { setAccessLogKey(it, logKey) }
        val after = anchor.latest(1)!!
        assertTrue(after.at > before.at && after.intact)
        assertTrue(verifyAccessLog(restored, 1, after))
    }

    @Test
    fun terminationWritesAFreshCheckpoint() {
        val db = keyedDb(); val anchor = AccessLogAnchor(tempDir(), key)
        val (one, two) = transaction(db) { List(2) { Clinics.insert { it[ownerEmail] = "a@b.c"; it[name] = "C$it"; it[createdAt] = 0 }[Clinics.id] } }
        transaction(db) { logAccess("a@b.c", one, "0102030405", AccessAction.CREATE, 1); logAccess("a@b.c", two, "0999999999", AccessAction.CREATE, 2) }
        anchor.write(db, one, now = 10); val twoBefore = anchor.write(db, two, now = 10)
        val clinic = Clinic(id = one, name = "C0")
        val exports = ExportService(db, anchor)
        exports.export(clinic, "a@b.c")
        assertIs<ExportService.Termination.Done>(exports.terminate(clinic, "C0", "a@b.c"))
        val latest = anchor.latest(one)!!
        assertTrue(latest.intact && latest.at > 10)
        assertTrue(verifyAccessLog(db, one, latest))
        assertEquals(twoBefore, anchor.latest(two))
    }

    /** A14 (F6): after the key changes, the clinic verifies from the checkpoint written as is. */
    @Test
    fun aRekeyedDatabaseVerifiesFromItsCheckpoint() {
        val other = ByteArray(32) { 9 }
        val db = keyedDb(); val anchor = AccessLogAnchor(tempDir(), other)
        transaction(db) { repeat(2) { logAccess("a@x.com", 1, "1700000001", AccessAction.READ) } }
        setAccessLogKey(db, other) // the backup was re-encrypted with another computer's key
        assertFalse(verifyAccessLog(db, 1))
        anchor.writeAsIs(db, 1, intact = true) // importForeign verified it with the old key
        transaction(db) { logAccess("a@x.com", 1, "1700000001", AccessAction.RESTORE) }
        assertTrue(verifyAccessLog(db, 1, anchor.latest(1)))
    }

    @Test
    fun logVerificationWritesOpsChecksAndCheckpoints() {
        val db = keyedDb(); val anchor = AccessLogAnchor(tempDir(), key)
        transaction(db) { logAccess("a@c.ec", 1, "1700000001", AccessAction.READ, 1); logAccess("a@c.ec", 2, "1700000002", AccessAction.READ, 2) }
        verifyAccessLogs(db, anchor, now = 10)
        transaction(db) { exec("UPDATE access_log SET email = 'x@y.z' WHERE clinic_id = 2") }
        verifyAccessLogs(db, null, now = 20) // without an anchor too, upserting the same rows
        assertEquals(
            mapOf("access_log:1" to true, "access_log:2" to false),
            transaction(db) { OpsChecks.selectAll().associate { it[OpsChecks.name] to it[OpsChecks.ok] } }.filterKeys { it.startsWith("access_log:") },
        )
        assertEquals(10, anchor.latest(2)!!.at)
    }

    @Test
    fun missingAnchorDirDoesNotStopTheServer() = testApplication {
        val blocker = File.createTempFile("not-a-dir", ".txt").apply { deleteOnExit() } // a file where the folder should be
        val db = testDatabase()
        application { module(db, accessLogKey = key, anchorDir = File(blocker, "anchor")) }
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
        assertNull(AccessLogAnchor(File(blocker, "anchor"), key).write(db, 1))
    }
}
