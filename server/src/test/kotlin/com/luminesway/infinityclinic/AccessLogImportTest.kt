package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.ACCESS_LOG_BATCH
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.AccessLogImport
import com.luminesway.infinityclinic.audit.AccessLogImported
import com.luminesway.infinityclinic.audit.AccessLogLine
import com.luminesway.infinityclinic.audit.chainIntact
import com.luminesway.infinityclinic.audit.clinicKey
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.audit.hashOf
import com.luminesway.infinityclinic.audit.importAccessLines
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.micrometer.core.instrument.Metrics
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.zip.ZipInputStream
import kotlin.test.*

/** R-22 (A04): a desktop's lines land in the clinic's central chain, once, and a tampered batch is kept but flagged. */
class AccessLogImportTest {
    private val node = "3f0c2a7e-1b2c-4d5e-8f90-123456789abc"

    /** A desktop's chain for one clinic, as A03 stores it. */
    private fun desktopLines(vararg docs: String): List<AccessLogLine> {
        var prev = ""
        return docs.mapIndexed { i, d ->
            val e = AccessEntry(1_000L + i, "ana@clinica.com", 99, d, AccessAction.READ)
            AccessLogLine(e, prev, hashOf(prev, e), 2).also { prev = it.hash }
        }
    }

    private fun lines(db: Database) = transaction(db) { AccessLogTable.selectAll().orderBy(AccessLogTable.id).toList() }

    @Test
    fun linesAreImportedOnceIntoTheClinicChain() {
        val db = testDatabase()
        val batch = desktopLines("a", "b", "c")
        assertEquals(batch[1].hash, transaction(db) { importAccessLines(7, node, batch.take(2)) })
        transaction(db) { importAccessLines(7, node, batch) } // resend with one more: only "c" is new
        val rows = lines(db)
        assertEquals(listOf("a", "b", "c"), rows.map { it[AccessLogTable.document] })
        assertTrue(rows.all { it[AccessLogTable.clinicId] == 7L && it[AccessLogTable.originNode] == node && it[AccessLogTable.at] < 2_000 })
        assertEquals(batch.map { it.hash }, rows.map { it[AccessLogTable.originHash] })
        assertTrue(rows.all { it[AccessLogTable.receivedAt] != null })
        assertTrue(verifyAccessLog(db, 7))
    }

    @Test
    fun aTamperedBatchIsKeptAndFlagged() {
        val db = testDatabase()
        transaction(db) { importAccessLines(7, node, tampered()) }
        val rows = lines(db)
        assertEquals(listOf("READ", "READ", "NODE_LOG_BROKEN"), rows.map { it[AccessLogTable.action] })
        assertEquals(node.replace("-", ""), rows.last()[AccessLogTable.document])
        assertTrue(verifyAccessLog(db, 7))
    }

    private fun tampered() = desktopLines("a", "b").let { it.take(1) + it[1].copy(entry = it[1].entry.copy(email = "x@y.z")) }

    @Test
    fun aBatchThatSkipsLinesIsFlagged() {
        val db = testDatabase()
        val all = desktopLines("a", "b", "c")
        transaction(db) { importAccessLines(7, node, all.take(1)); importAccessLines(7, node, all.drop(2)) }
        assertEquals("NODE_LOG_BROKEN", lines(db).last()[AccessLogTable.action])
    }

    /** A12: the import counts its lines and broken batches. */
    @Test
    fun importCountsLinesAndBrokenBatches() {
        val registry = SimpleMeterRegistry()
        Metrics.addRegistry(registry)
        try {
            transaction(testDatabase()) { importAccessLines(7, node, tampered()) }
            assertEquals(2.0, registry.counter("sync_import_lines_total").count())
            assertEquals(1.0, registry.counter("sync_import_broken_total").count())
        } finally {
            Metrics.removeRegistry(registry)
        }
    }

    /** Signs up an administrator with a clinic and a branch, and a WORKER of it; returns (admin, worker, clinic). */
    private suspend fun ApplicationTestBuilder.clinicWithWorker(): Triple<io.ktor.client.HttpClient, io.ktor.client.HttpClient, Clinic> {
        val admin = signUp("doc@clinica.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        admin.postJson("/clinics/${clinic.id}/members", Member("ana@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.MEDICINA))
        return Triple(admin, signUp("ana@clinica.com"), clinic)
    }

    @Test
    fun onlyTheAdministratorImports() = testApplication {
        application { module(testDatabase()) }
        val (admin, worker, clinic) = clinicWithWorker()
        val url = "/clinics/${clinic.id}/access-log/import"
        val batch = desktopLines("a")
        val ok = admin.postJson(url, AccessLogImport(node, batch))
        assertEquals(HttpStatusCode.OK, ok.status)
        assertEquals(AccessLogImported(batch.single().hash), ok.body<AccessLogImported>())
        assertEquals(HttpStatusCode.NotFound, worker.postJson(url, AccessLogImport(node, batch)).status)
        assertEquals(HttpStatusCode.BadRequest, admin.postJson(url, AccessLogImport("x", batch)).status)
        assertEquals(HttpStatusCode.BadRequest, admin.postJson(url, AccessLogImport(node, List(ACCESS_LOG_BATCH + 1) { batch.single() })).status)
        val log = admin.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertEquals(1, log.entries.count { it.document == "a" && it.email == "ana@clinica.com" && it.clinicId == clinic.id })
    }

    @Test
    fun linesComeOldestFirstAfterTheCursor() = testApplication {
        application { module(testDatabase()) }
        val (admin, worker, clinic) = clinicWithWorker()
        admin.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id))
        repeat(3) { admin.get("/clinics/${clinic.id}/patients/1700000001") }
        val url = "/clinics/${clinic.id}/access-log/lines"
        val all = admin.get(url).body<List<AccessLogLine>>()
        assertTrue(chainIntact(all))
        assertEquals(all.map { it.entry.at }.sorted(), all.map { it.entry.at })
        assertEquals(3, all.count { it.entry.action == AccessAction.READ })
        assertEquals(all.drop(2), admin.get(url) { parameter("after", all[1].hash) }.body<List<AccessLogLine>>())
        assertEquals(all, admin.get(url) { parameter("after", "desconocido") }.body<List<AccessLogLine>>())
        assertEquals(all, admin.get(url).body<List<AccessLogLine>>()) // reading the lines logs nothing
        assertEquals(HttpStatusCode.NotFound, worker.get(url).status)
    }

    /** R-33: imported lines go in the clinic's export and are erased with it. */
    @Test
    fun exportCarriesImportedLinesAndTerminationErasesThem() {
        val db = testDatabase()
        val clinic = (ClinicService(db).create("doc@clinica.com", Clinic(name = "Norte")) as ClinicService.Created.New).clinic
        transaction(db) { importAccessLines(clinic.id, node, desktopLines("a")) }
        val zip = ExportService(db).export(clinic, "doc@clinica.com")
        val files = buildMap { ZipInputStream(zip.inputStream()).use { z -> while (true) put((z.nextEntry ?: break).name, z.readBytes().decodeToString()) } }
        val json = Json { ignoreUnknownKeys = true }
        assertTrue(json.decodeFromString<AccessLog>(files.getValue("bitacora.json")).entries.any { it.document == "a" && it.email == "ana@clinica.com" })
        assertTrue(chainIntact(json.decodeFromString<List<AccessLogLine>>(files.getValue("bitacora-cadena.json"))))
        assertIs<ExportService.Termination.Done>(ExportService(db).terminate(clinic, "Norte", "doc@clinica.com"))
        assertEquals(0, transaction(db) { AccessLogTable.selectAll().where { AccessLogTable.originNode eq node }.count() })
    }

    /** R-22 (A04 + F6): a keyed desktop batch is checked by its links and re-signed here with this server's key. */
    @Test
    fun aKeyedDesktopBatchIsReSignedInTheClinicChain() {
        val db = testDatabase(); setAccessLogKey(db, ByteArray(32) { 1 })
        val desktopKey = clinicKey(ByteArray(32) { 2 }, 99)
        var prev = ""
        val batch = listOf("a", "b").mapIndexed { i, d ->
            val e = AccessEntry(1_000L + i, "ana@clinica.com", 99, d, AccessAction.READ)
            AccessLogLine(e, prev, hashOf(prev, e, desktopKey), 3).also { prev = it.hash }
        }
        transaction(db) { importAccessLines(7, node, batch) }
        val rows = lines(db)
        assertEquals(listOf(3, 3), rows.map { it[AccessLogTable.hashVersion] })
        assertEquals(listOf(3, 3), rows.map { it[AccessLogTable.originVersion] })
        assertEquals(batch.map { it.hash }, rows.map { it[AccessLogTable.originHash] })
        assertTrue(rows.none { it[AccessLogTable.action] == AccessAction.NODE_LOG_BROKEN.name })
        assertTrue(verifyAccessLog(db, 7))
        transaction(db) { importAccessLines(7, node, listOf(batch[1].copy(prevHash = "x"))) } // already there: ignored
        assertEquals(2, lines(db).size)
    }
}
