package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.patients.PatientService
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** R-23: backups are encrypted, verified, restorable elsewhere with the same data, and only the newest 30 stay. */
class LocalBackupsTest {
    private val key = "33".repeat(32)
    private val root = createTempDirectory("backups-test").toFile().apply { deleteOnExit() }
    private val dir = File(root, "backups")

    private fun addPatient(path: String, document: String) = transaction(connectDatabase(path, key)) {
        val clinic = Clinics.insert { it[ownerEmail] = "a@b.c"; it[name] = "C"; it[createdAt] = 0 }[Clinics.id]
        Patients.insert {
            it[clinicId] = clinic; it[Patients.document] = document; it[firstSurname] = "Pérez"; it[firstName] = "Ana"
            it[birthDate] = "1990-01-01"; it[createdAt] = 0
        }
    }

    private fun documents(path: String) = transaction(connectDatabase(path, key)) { Patients.selectAll().map { it[Patients.document] } }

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
        restorer.restoreOnNextStart(backup.name)
        restorer.applyPendingRestore()
        assertEquals(listOf("0102030405"), documents(other))
        assertTrue(restorer.names().any { it.startsWith("before-restore-") }) // what was there is kept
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

        backups.restoreOnNextStart(before)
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
        transaction(db) { logAccess("a@b.c", clinic, "", AccessAction.MEMBER_UPDATE, 3, member = "m@b.c") } // C14: the member is hashed, so it must travel
        assertTrue(PatientService(db).eraseContact(clinic, "0102030405", "a@b.c") != null)
        val written = transaction(db) { AccessLogTable.selectAll().map { it[AccessLogTable.hash] } }

        backups.restoreOnNextStart(before)
        backups.applyPendingRestore()
        val restored = connectDatabase(source, key)
        val rows = transaction(restored) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }
        assertEquals(written, rows.take(written.size).map { it[AccessLogTable.hash] }) // same lines, same hashes
        assertEquals(listOf("CREATE", "READ", "MEMBER_UPDATE", "ERASE_CONTACT", "RESTORE"), rows.map { it[AccessLogTable.action] })
        assertEquals("system", rows.last()[AccessLogTable.email])
        assertTrue(verifyAccessLog(restored))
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
