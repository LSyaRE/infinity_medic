package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.audit.verifyAccessLogs
import com.luminesway.infinityclinic.auth.Credentials
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

class MetricsTest {
    @Test
    fun seriesUseTheRouteTemplateNeverTheDocument() = testApplication {
        application { module(testDatabase(), metricsToken = "m") }
        val ana = signUp("ana@clinica.com")
        ana.get("/clinics/1/patients/1712345678")                // matched route (404 inside: not her clinic)
        ana.get("/clinics/1/patients/1712345678/nothing-here")   // unmatched route
        ana.delete("/clinics/1/members/luis@clinica.com")
        val body = client.get("/metrics") { bearerAuth("m") }.bodyAsText()
        assertTrue("patients/{document}" in body, body)
        assertFalse("1712345678" in body, body)
        assertFalse("@" in body, body)
    }

    @Test
    fun metricsNeedTheToken() = testApplication {
        application { module(testDatabase(), metricsToken = "m") }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/metrics").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/metrics") { bearerAuth("otro") }.status)
    }

    @Test
    fun withoutATokenThereAreNoMetrics() = testApplication {
        application { module(testDatabase(), metricsToken = null) } // the desktop's embedded server
        assertEquals(HttpStatusCode.NotFound, client.get("/metrics").status)
    }

    @Test
    fun prometheusNeedsNoAppVersion() = testApplication {
        application { module(testDatabase(), metricsToken = "m"); requireClientVersion() }
        assertEquals(HttpStatusCode.OK, client.get("/metrics") { bearerAuth("m") }.status)
    }

    @Test
    fun failedLoginsAreCounted() = testApplication {
        application { module(testDatabase(), metricsToken = "m") }
        jsonClient().postJson("/auth/login", Credentials("nadie@clinica.com", "incorrecta"))
        assertContains(client.get("/metrics") { bearerAuth("m") }.bodyAsText(), "login_failures_total 1.0")
    }

    @Test
    fun rateLimitedLoginsAreCounted() = testApplication {
        application { module(testDatabase(), metricsToken = "m") }
        repeat(6) { jsonClient().postJson("/auth/login", Credentials("nadie@clinica.com", "incorrecta")) } // the 6th is locked
        assertContains(client.get("/metrics") { bearerAuth("m") }.bodyAsText(), "rate_limited_total 1.0")
    }

    /** A12, R-22, R-25: the periodic verification leaves one ops_checks row per clinic. */
    @Test
    fun logVerificationRecordsOneCheckPerClinic() {
        val db = testDatabase()
        transaction(db) {
            logAccess("a@c.ec", 1, "1700000001", AccessAction.READ, 1)
            logAccess("a@c.ec", 2, "1700000002", AccessAction.READ, 2)
        }
        verifyAccessLogs(db, now = 10)
        val checks = transaction(db) { OpsChecks.selectAll().associate { it[OpsChecks.name] to it[OpsChecks.ok] } }
        assertEquals(mapOf("access_log:1" to true, "access_log:2" to true), checks)
    }

    /** A12: ops_checks rows become gauges, read from the database on every scrape. */
    @Test
    fun opsChecksAreGauges() = testApplication {
        val db = testDatabase()
        application { module(db, metricsToken = "m") }
        transaction(db) { logAccess("a@c.ec", 1, "1700000001", AccessAction.READ, 1) }
        verifyAccessLogs(db)
        recordCheck(db, RESTORE_TEST_CHECK, true)
        val body = client.get("/metrics") { bearerAuth("m") }.bodyAsText()
        assertContains(body, "access_log_verified{clinic=\"1\"} 1.0")
        assertContains(body, "backup_restore_test_ok 1.0")
        assertContains(body, "ops_check_age_seconds{check=\"backup_restore_test\"}")
        assertContains(body, "ops_check_age_seconds{check=\"access_log:1\"}")
    }

    @Test
    fun routeLabelDropsSelectorsAndRedacts() {
        assertEquals(
            "/clinics/{id}/patients/{document}",
            metricRoute("/clinics/{id}/(authenticate \"bearer\")/patients/{document}/(method:GET)"),
        )
        assertEquals("/clinics/1/patients/*/x", metricRoute("/clinics/1/patients/1712345678/x"))
    }
}
