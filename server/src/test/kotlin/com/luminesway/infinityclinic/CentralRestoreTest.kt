package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.patients.PatientService
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.*

/**
 * A07, F2 T5: a restored copy of the central database is checked (weekly restore test) and adopted before it replaces
 * the live one, so erasures (R-32), terminations (R-33), the access log (R-22) and the sync epoch (A09) survive it.
 */
class CentralRestoreTest {
    /** One clinic with one patient: same ids in every fresh database. */
    private fun withPatient(db: Database = testDatabase(), document: String = "0102030405") = db.also {
        transaction(it) {
            val clinic = Clinics.insert { c -> c[ownerEmail] = "a@b.c"; c[name] = "C"; c[createdAt] = 0 }[Clinics.id]
            Patients.insert { p ->
                p[clinicId] = clinic; p[Patients.document] = document; p[firstSurname] = "Pérez"; p[firstName] = "Ana"
                p[birthDate] = "1990-01-01"; p[createdAt] = 0; p[phone] = "0991234567"
            }
        }
    }

    private fun checks(db: Database) = transaction(db) { OpsChecks.selectAll().associate { it[OpsChecks.name] to (it[OpsChecks.ok] to it[OpsChecks.at]) } }

    private fun actions(db: Database) = transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).map { it[AccessLogTable.action] } }

    @Test
    fun aRestoreWithPatientsAndAnIntactLogPasses() {
        val record = testDatabase()
        assertTrue(verifyRestore(withPatient(), record, now = 42))
        assertEquals(mapOf(RESTORE_TEST_CHECK to (true to 42L)), checks(record))
    }

    @Test
    fun anEmptyRestoreFails() {
        val record = testDatabase()
        assertFalse(verifyRestore(testDatabase(), record, now = 42))
        assertEquals(false to 42L, checks(record)[RESTORE_TEST_CHECK])
    }

    @Test
    fun aRestoreWithABrokenLogFails() {
        val restored = withPatient()
        transaction(restored) { logAccess("a@b.c", 1, "0102030405", AccessAction.READ, 1) }
        transaction(restored) { AccessLogTable.update { it[email] = "x@b.c" } }
        assertFalse(verifyRestore(restored, testDatabase(), now = 1))
    }

    @Test
    fun adoptedRestoreGetsANewEpochAndARestoreLine() {
        val restored = withPatient()
        val current = withPatient()
        val before = databaseEpoch(restored)
        adoptRestore(restored, current, "operador@empresa")
        assertNotEquals(before, databaseEpoch(restored))
        val last = transaction(restored) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).last() }
        assertEquals(AccessAction.RESTORE.name to "operador@empresa", last[AccessLogTable.action] to last[AccessLogTable.email])
        assertTrue(verifyAccessLog(restored))
    }

    @Test
    fun aContactErasedAfterTheBackupStaysErased() { // R-32
        val restored = withPatient()
        val current = withPatient()
        assertNotNull(PatientService(current).eraseContact(1, "0102030405", "a@b.c"))
        adoptRestore(restored, current, "operador@empresa")
        val row = transaction(restored) { Patients.selectAll().single() }
        assertNull(row[Patients.phone])
        assertNotNull(row[Patients.contactErasedAt])
        assertEquals(listOf("ERASE_CONTACT", "RESTORE"), actions(restored))
    }

    @Test
    fun aClinicTerminatedAfterTheBackupStaysErased() { // R-33, C28
        val restored = withPatient()
        val current = withPatient()
        val clinic = Clinic(id = 1, name = "C")
        ExportService(current).export(clinic, "a@b.c")
        assertIs<ExportService.Termination.Done>(ExportService(current).terminate(clinic, "C", "a@b.c"))
        adoptRestore(restored, current, "operador@empresa")
        transaction(restored) {
            assertEquals(0L, Clinics.selectAll().count())
            assertEquals(0L, Patients.selectAll().count())
        }
        assertEquals("DELETE", actions(restored).last()) // its DELETE line is kept; no RESTORE line for a clinic that is gone
        assertTrue(verifyAccessLog(restored))
    }

    @Test
    fun logLinesWrittenAfterTheBackupAreCarriedOver() { // R-22
        val restored = withPatient()
        val current = withPatient()
        transaction(current) { logAccess("a@b.c", 1, "0102030405", AccessAction.READ, 5) }
        adoptRestore(restored, current, "operador@empresa")
        assertEquals(listOf("READ", "RESTORE"), actions(restored))
        assertTrue(verifyAccessLog(restored))
    }

    @Test
    fun withoutTheLiveDatabaseOnlyEpochAndRestoreLine() {
        val restored = withPatient()
        val before = databaseEpoch(restored)
        adoptRestore(restored, current = null, by = "operador@empresa")
        assertNotEquals(before, databaseEpoch(restored))
        assertEquals(listOf("RESTORE"), actions(restored))
    }
}
