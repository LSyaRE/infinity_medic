package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.PatientSummary
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A07: on PostgreSQL several connections write at once; SERIALIZABLE plus Exposed's retries keep read-then-write code
 * serial. Skipped without CLINIC_TEST_PG_URL (SQLite has one writer, so there is nothing to race).
 */
class ConcurrencyTest {
    @Test
    fun twoEditsOfOnePatientNeverShareAVersion() {
        requirePostgres()
        val db = testDatabase()
        val clinic = (ClinicService(db).create("doc@c.ec", Clinic(name = "Norte")) as ClinicService.Created.New).clinic
        val base = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1))
        assertNotNull(PatientService(db).create(clinic.id, base, "doc@c.ec"))
        val pool = Executors.newFixedThreadPool(2)
        listOf("Ana", "Eva").map { n -> pool.submit<PatientSummary?> { PatientService(db).update(clinic.id, "1700000001", base.copy(firstName = n), "doc@c.ec") } }
            .forEach { it.get() } // R-12: both edits land, neither fails
        pool.shutdown()
        assertEquals(listOf(1, 2), transaction(db) { PatientVersions.selectAll().map { it[PatientVersions.version] }.sorted() })
        assertEquals(3, transaction(db) { Patients.selectAll().single()[Patients.version] })
    }

    @Test
    fun concurrentLogLinesKeepTheChainIntact() {
        requirePostgres()
        val db = testDatabase()
        val pool = Executors.newFixedThreadPool(8)
        (1..40).map { i ->
            pool.submit { transaction(db) { logAccess("u$i@c.ec", (i % 2 + 1).toLong(), "17000000${i % 10}", AccessAction.READ, i.toLong()) } }
        }.forEach { it.get() }
        pool.shutdown()
        assertTrue(verifyAccessLog(db)) // R-22: the chain never forks
    }
}
