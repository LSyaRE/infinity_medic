package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.backup.WrongRecoveryPhrase
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.MemberChange
import com.luminesway.infinityclinic.audit.accessLogOf
import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.patients.PatientService
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** R-23: backups are encrypted, verified, restorable elsewhere with the same data, and only the newest 30 stay. */
class LocalBackupsTest {
    private val key = "33".repeat(32)
    private val root = createTempDirectory("backups-test").toFile().apply { deleteOnExit() }
    private val dir = File(root, "backups")

    /** Opens a desktop database as the desktop does: with its access-log key registered (F6), so its lines are keyed. */
    private fun connectDatabase(path: String, key: String) =
        com.luminesway.infinityclinic.connectDatabase(path, key).also { setAccessLogKey(it, deriveAccessLogKey(key)) }

    private fun addPatient(path: String, document: String, key: String = this.key) = transaction(connectDatabase(path, key)) {
        val clinic = Clinics.insert { it[ownerEmail] = "a@b.c"; it[name] = "C"; it[createdAt] = 0 }[Clinics.id]
        Patients.insert {
            it[clinicId] = clinic; it[Patients.document] = document; it[firstSurname] = "Pérez"; it[firstName] = "Ana"
            it[birthDate] = "1990-01-01"; it[createdAt] = 0
        }
    }

    private fun documents(path: String, key: String = this.key) = transaction(connectDatabase(path, key)) { Patients.selectAll().map { it[Patients.document] } }

    /** A14: computer A makes a phrase and a backup; computer B, with its own key, imports it. */
    private fun foreignBackup(tamper: Boolean = false): Triple<File, String, String> {
        val keyA = "55".repeat(32)
        val source = File(root, "a/clinic.db").apply { parentFile.mkdirs() }.path
        addPatient(source, "0102030405", keyA)
        val db = connectDatabase(source, keyA)
        val clinic = transaction(db) { Patients.selectAll().single()[Patients.clinicId] }
        transaction(db) { logAccess("a@b.c", clinic, "0102030405", AccessAction.CREATE) }
        val a = LocalBackups(source, keyA, File(root, "a/backups"))
        assertFalse(a.hasRecovery())
        val phrase = a.setUpRecovery()
        assertTrue(a.hasRecovery())
        val backup = File(root, "a/backups/${a.backUp().file!!}")
        assertTrue(File(root, "a/backups/clinic.recovery").isFile)
        if (tamper) transaction(connectDatabase(backup.path, keyA)) { AccessLogTable.update { it[AccessLogTable.email] = "x@y.z" } }
        val target = File(root, "b/clinic.db").apply { parentFile.mkdirs() }.path
        addPatient(target, "9999999999", key) // the new computer's own, nearly empty database
        return Triple(backup, phrase, target)
    }

    @Test
    fun aBackupOpensOnAnotherComputerWithThePhraseOnly() { // A14, R-23, R-22
        val (backup, phrase, target) = foreignBackup()
        val anchor = AccessLogAnchor(File(root, "b/anchor"), deriveAccessLogKey(key))
        val b = LocalBackups(target, key, File(root, "b/backups"), anchor)
        assertFailsWith<WrongRecoveryPhrase> { b.importForeign(backup.path, RecoveryKey.newPhrase(), "a@b.c") }
        assertTrue(b.names().isEmpty()) // nothing written
        b.importForeign(backup.path, phrase, "a@b.c")
        b.applyPendingRestore()
        assertEquals(listOf("0102030405"), documents(target, key))
        val restored = connectDatabase(target, key)
        val clinic = transaction(restored) { Patients.selectAll().single()[Patients.clinicId] }
        assertFalse(verifyAccessLog(restored, clinic))                  // F6: the other computer's keyed lines don't recompute here
        assertTrue(anchor.latest(clinic)!!.intact)                      // F6: checked with its key before the rekey
        assertTrue(verifyAccessLog(restored, clinic, anchor.latest(clinic))) // F6: and verified from that checkpoint
        val actions = transaction(restored) { AccessLogTable.selectAll().map { it[AccessLogTable.action] to it[AccessLogTable.email] } }
        assertTrue("RESTORE" to "a@b.c" in actions, "$actions") // by who asked (C27)
        assertFalse(actions.any { it.first == "LOG_BROKEN" })
        // Same phrase, this computer's key: the phrase keeps opening its backups.
        assertEquals(key, RecoveryKey.unwrap(File(root, "b/clinic.recovery").readText(), phrase))
        assertEquals(key, RecoveryKey.unwrap(File(root, "b/backups/clinic.recovery").readText(), phrase))
    }

    @Test
    fun aForeignBackupWithAnAlteredLogIsRestoredAndSaysSo() { // A14, R-22, R-25 (like C17)
        val (backup, phrase, target) = foreignBackup(tamper = true)
        val anchor = AccessLogAnchor(File(root, "b/anchor"), deriveAccessLogKey(key))
        val b = LocalBackups(target, key, File(root, "b/backups"), anchor)
        b.importForeign(backup.path, phrase, "a@b.c")
        val imported = b.names().single()
        b.applyPendingRestore()
        val rows = transaction(connectDatabase(target, key)) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }
        val broken = rows.single { it[AccessLogTable.action] == "LOG_BROKEN" }
        assertEquals(imported.removePrefix("clinic-").removeSuffix(".db.enc"), broken[AccessLogTable.document])
        assertEquals("a@b.c", broken[AccessLogTable.email])
        assertFalse(anchor.latest(broken[AccessLogTable.clinicId])!!.intact) // F6: the checkpoint keeps it broken
    }

    @Test
    fun importingWithoutTheRecoveryBlockSaysSo() { // A14
        val (backup, _, target) = foreignBackup()
        File(backup.parentFile, "clinic.recovery").delete()
        val b = LocalBackups(target, key, File(root, "b/backups"))
        assertFailsWith<IllegalArgumentException> { b.importForeign(backup.path, RecoveryKey.newPhrase(), "a@b.c") }
    }

    @Test
    fun backupRestoresInAnotherPathWithTheSameData() {
        val source = File(root, "clinic.db").path
        addPatient(source, "0102030405")
        val status = LocalBackups(source, key, dir).backUp()
        assertTrue(status.ok, status.error)
        val backup = File(dir, status.file!!)
        assertTrue(isEncryptedDatabase(backup))
        assertFalse(backup.readBytes().decodeToString().contains("0102030405"))
        assertNull(LocalBackups(source, key, dir).backUpIfDue()) // today's is done

        val other = File(root, "other.db").path
        addPatient(other, "9999999999")
        val restorer = LocalBackups(other, key, dir)
        restorer.restoreOnNextStart(backup.name, "a@b.c")
        restorer.applyPendingRestore()
        assertEquals(listOf("0102030405"), documents(other))
        assertTrue(restorer.names().any { it.startsWith("before-restore-") }) // what was there is kept
    }

    /** A09 (R-12): a restored database tells syncs it went back in time, with an epoch neither it nor the backup had. */
    @Test
    fun restoringRenewsTheEpoch() {
        val source = File(root, "epoch.db").path
        addPatient(source, "0102030405")
        val before = databaseEpoch(connectDatabase(source, key))
        val backups = LocalBackups(source, key, dir)
        val backup = backups.backUp().file!!
        backups.restoreOnNextStart(backup, "a@b.c")
        backups.applyPendingRestore()
        val after = databaseEpoch(connectDatabase(source, key))
        assertTrue(after != before, "the restored database keeps the backup's epoch")
    }

    @Test
    fun restoringAnOlderBackupKeepsTheContactErased() { // R-32
        val source = File(root, "erased.db").path
        addPatient(source, "0102030405")
        val db = connectDatabase(source, key)
        transaction(db) { Patients.update { it[phone] = "0991234567"; it[email] = "ana@correo.ec" } }
        val backups = LocalBackups(source, key, dir)
        val before = backups.backUp().file!!
        val clinic = transaction(db) { Patients.selectAll().single()[Patients.clinicId] }
        assertTrue(PatientService(db).eraseContact(clinic, "0102030405", "a@b.c") != null)

        backups.restoreOnNextStart(before, "a@b.c")
        backups.applyPendingRestore()
        val row = transaction(connectDatabase(source, key)) { Patients.selectAll().single() }
        assertEquals(null to null, row[Patients.phone] to row[Patients.email])
        assertTrue(row[Patients.contactErasedAt] != null)
        assertEquals(1L, transaction(connectDatabase(source, key)) { ErasureRequests.selectAll().count() }) // carried over
    }

    @Test
    fun restoringKeepsTheAccessLogWrittenAfterTheBackup() { // R-22
        val source = File(root, "logged.db").path
        addPatient(source, "0102030405")
        val db = connectDatabase(source, key)
        val clinic = transaction(db) { Patients.selectAll().single()[Patients.clinicId] }
        transaction(db) { logAccess("a@b.c", clinic, "0102030405", AccessAction.CREATE, 1) }
        val backups = LocalBackups(source, key, dir)
        val before = backups.backUp().file!!
        transaction(db) { logAccess("a@b.c", clinic, "0102030405", AccessAction.READ, 2) }
        transaction(db) { logAccess("a@b.c", clinic, "", AccessAction.MEMBER_UPDATE, 3, member = "m@b.c", change = MemberChange(Role.ADMIN, oldRole = Role.WORKER)) } // C14, C19: hashed, so they must travel
        assertTrue(PatientService(db).eraseContact(clinic, "0102030405", "a@b.c") != null)
        val written = transaction(db) { AccessLogTable.selectAll().map { it[AccessLogTable.hash] } }

        backups.restoreOnNextStart(before, "admin@b.c")
        backups.applyPendingRestore()
        val restored = connectDatabase(source, key)
        val rows = transaction(restored) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }
        assertEquals(written, rows.take(written.size).map { it[AccessLogTable.hash] }) // same lines, same hashes
        assertEquals(listOf("CREATE", "READ", "MEMBER_UPDATE", "ERASE_CONTACT", "RESTORE"), rows.map { it[AccessLogTable.action] })
        assertEquals("admin@b.c", rows.last()[AccessLogTable.email]) // C27: who asked, not "system"
        assertEquals(MemberChange(Role.ADMIN, oldRole = Role.WORKER), accessLogOf(restored, clinic).entries.single { it.member != null }.change)
        assertTrue(verifyAccessLog(restored))
    }

    @Test
    fun restoringABackupOlderThanATerminationKeepsTheClinicErased() { // C28, R-33, R-22
        val source = File(root, "terminated.db").path
        addPatient(source, "0102030405")
        addPatient(source, "0999999999") // in a second clinic
        val db = connectDatabase(source, key)
        val (ended, kept) = transaction(db) { Clinics.selectAll().orderBy(Clinics.id).map { it[Clinics.id] } }
        transaction(db) {
            logAccess("a@b.c", ended, "0102030405", AccessAction.CREATE, 1)
            logAccess("a@b.c", kept, "0999999999", AccessAction.CREATE, 2)
            ClinicExports.insert { it[clinicId] = ended; it[createdAt] = 0; it[zip] = ExposedBlob(byteArrayOf(1)) }
        }
        val backups = LocalBackups(source, key, dir)
        val before = backups.backUp().file!!
        transaction(db) { logAccess("a@b.c", kept, "0999999999", AccessAction.READ, 3) }
        val clinic = Clinic(id = ended, name = "C")
        ExportService(db).export(clinic, "a@b.c")
        assertIs<ExportService.Termination.Done>(ExportService(db).terminate(clinic, "C", "a@b.c"))

        backups.restoreOnNextStart(before, "admin@b.c")
        backups.applyPendingRestore()
        val restored = connectDatabase(source, key)
        transaction(restored) {
            assertEquals(listOf(kept), Clinics.selectAll().map { it[Clinics.id] })
            assertEquals(listOf("0999999999"), Patients.selectAll().map { it[Patients.document] })
            assertEquals(0L, ClinicExports.selectAll().count())
            val lines = AccessLogTable.selectAll().orderBy(AccessLogTable.id).map { it[AccessLogTable.clinicId] to it[AccessLogTable.action] }
            assertEquals(listOf(kept to "CREATE", kept to "READ", ended to "DELETE", kept to "RESTORE"), lines)
        }
        assertTrue(verifyAccessLog(restored))
    }

    @Test
    fun aRestoreAskedForByAnOlderVersionIsLoggedBySystem() { // C27: the old marker holds only the name
        val source = File(root, "old-marker.db").path
        addPatient(source, "0102030405")
        val backups = LocalBackups(source, key, dir)
        File(dir, "restore-pending.txt").writeText(backups.backUp().file!!)
        backups.applyPendingRestore()
        val last = transaction(connectDatabase(source, key)) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).last() }
        assertEquals("RESTORE" to "system", last[AccessLogTable.action] to last[AccessLogTable.email])
    }

    @Test
    fun restoringOverATamperedLogSaysSoAndKeepsTheBrokenCopy() { // C17, R-22
        val source = File(root, "tampered.db").path
        addPatient(source, "0102030405")
        val db = connectDatabase(source, key)
        val clinic = transaction(db) { Patients.selectAll().single()[Patients.clinicId] }
        transaction(db) { logAccess("a@b.c", clinic, "0102030405", AccessAction.READ, 1) }
        val backups = LocalBackups(source, key, dir)
        val before = backups.backUp().file!!
        transaction(db) { AccessLogTable.update { it[AccessLogTable.email] = "someone@else.c" } }
        assertFalse(verifyAccessLog(db))

        backups.restoreOnNextStart(before, "admin@b.c")
        backups.applyPendingRestore()
        val restored = connectDatabase(source, key)
        val rows = transaction(restored) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }
        assertEquals(listOf("READ", "LOG_BROKEN", "RESTORE"), rows.map { it[AccessLogTable.action] })
        val copy = "before-restore-${rows[1][AccessLogTable.document]}.db.enc"
        assertTrue(copy.endsWith("-broken-log.db.enc"), copy)
        // The evidence: still broken, while it is kept…
        val kept = File(root, "kept.db").apply { File(dir, copy).copyTo(this) }
        assertFalse(verifyAccessLog(connectDatabase(kept.path, key)))
        assertTrue(verifyAccessLog(restored))
        // …and dropped after the same 30 days as the others (R-32), since it holds contacts erased since.
        File(dir, copy).setLastModified(System.currentTimeMillis() - java.time.Duration.ofDays(BEFORE_RESTORE_DAYS + 1).toMillis())
        backups.applyPendingRestore()
        assertFalse(File(dir, copy).exists())
    }

    @Test
    fun beforeRestoreCopiesAreDroppedAfter30Days() { // C11, R-32
        val source = File(root, "expiry.db").path
        connectDatabase(source, key)
        dir.mkdirs()
        val now = System.currentTimeMillis()
        val day = java.time.Duration.ofDays(1).toMillis()
        val old = File(dir, "before-restore-2000-01-01_000000.db.enc").apply { writeText("x"); setLastModified(now - (BEFORE_RESTORE_DAYS + 1) * day) }
        val recent = File(dir, "before-restore-2000-01-02_000000.db.enc").apply { writeText("x"); setLastModified(now - (BEFORE_RESTORE_DAYS - 1) * day) }
        val backup = File(dir, "clinic-2000-01-01_000000.db.enc").apply { writeText("x"); setLastModified(now - (BEFORE_RESTORE_DAYS + 1) * day) }
        LocalBackups(source, key, dir).applyPendingRestore() // on every start, even with no restore asked for
        assertFalse(old.exists())
        assertTrue(recent.exists())
        assertTrue(backup.exists()) // regular backups follow KEEP, not the age
    }

    @Test
    fun keepsTheNewest30() {
        val source = File(root, "clinic.db").path
        connectDatabase(source, key)
        dir.mkdirs()
        repeat(31) { File(dir, "clinic-2000-01-${(it + 1).toString().padStart(2, '0')}_000000.db.enc").writeText("old") }
        assertTrue(LocalBackups(source, key, dir).backUp().ok)
        val left = dir.listFiles { f -> f.name.startsWith("clinic-") }!!.map { it.name }
        assertEquals(30, left.size)
        assertFalse("clinic-2000-01-01_000000.db.enc" in left)
        assertFalse("clinic-2000-01-02_000000.db.enc" in left)
    }
}
