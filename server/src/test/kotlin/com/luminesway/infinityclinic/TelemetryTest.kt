package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.sync.NodeTelemetry
import com.luminesway.infinityclinic.sync.SyncError
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

/** A12, R-25, R-26: desktops report their sync, backup and log health to the clinic's administrators, without patient data. */
class TelemetryTest {
    private val node = "3f0c2a52-7d3e-4c1b-9a51-2b6f1c0e9d11"
    private val report = NodeTelemetry(node, "1.0.0", lastSyncOkAt = 1_000, lastSyncError = null, openConflicts = 2, backupLastOkAt = 500, localLogIntact = true)

    private suspend fun ApplicationTestBuilder.clinicOf(admin: io.ktor.client.HttpClient) = admin.post("/clinics") {
        contentType(ContentType.Application.Json)
        setBody(Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
    }.body<Clinic>()

    @Test
    fun anAdministratorReportsAndListsItsNodes() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = clinicOf(admin)
        assertEquals(HttpStatusCode.NoContent, admin.postJson("/clinics/${clinic.id}/telemetry", report).status)
        assertEquals(HttpStatusCode.NoContent, admin.postJson("/clinics/${clinic.id}/telemetry", report.copy(lastSyncError = SyncError.NETWORK)).status)
        assertEquals(listOf(report.copy(lastSyncError = SyncError.NETWORK)), admin.get("/clinics/${clinic.id}/nodes").body<List<NodeTelemetry>>())
    }

    @Test
    fun unknownFieldsAreRefused() = testApplication { // R-46: no free text sneaks in
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = clinicOf(admin)
        val body = """{"nodeId":"$node","appVersion":"1.0.0","lastSyncOkAt":null,"lastSyncError":null,"openConflicts":0,"backupLastOkAt":null,"localLogIntact":null,"note":"Torres"}"""
        val r = admin.post("/clinics/${clinic.id}/telemetry") { contentType(ContentType.Application.Json); setBody(body) }
        assertEquals(HttpStatusCode.BadRequest, r.status)
    }

    @Test
    fun anInvalidNodeIdIsRefused() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = clinicOf(admin)
        val r = admin.postJson("/clinics/${clinic.id}/telemetry", report.copy(nodeId = "Torres"))
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertEquals("[\"NODE_ID\"]", r.bodyAsText())
    }

    @Test
    fun aMemberWhoIsNotAdministratorGets404() = testApplication {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = clinicOf(admin)
        admin.postJson("/clinics/${clinic.id}/members", Member("medico@clinica.com", Role.WORKER, clinic.branches.single().id, staffType = StaffType.MEDICINA))
        val worker = signUp("medico@clinica.com")
        assertEquals(HttpStatusCode.NotFound, worker.postJson("/clinics/${clinic.id}/telemetry", report).status)
        assertEquals(HttpStatusCode.NotFound, worker.get("/clinics/${clinic.id}/nodes").status)
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get("/clinics/${clinic.id}/nodes").status)
    }

    @Test
    fun nodeAgesAreMetrics() = testApplication {
        application { module(testDatabase(), metricsToken = "m") }
        val admin = signUp("admin@clinica.com")
        val clinic = clinicOf(admin)
        admin.postJson("/clinics/${clinic.id}/telemetry", report)
        val body = client.get("/metrics") { bearerAuth("m") }.bodyAsText()
        assertContains(body, "node_last_sync_age_seconds{clinic=\"${clinic.id}\",node=\"$node\"}")
        assertContains(body, "node_backup_age_seconds{clinic=\"${clinic.id}\",node=\"$node\"}")
    }
}
