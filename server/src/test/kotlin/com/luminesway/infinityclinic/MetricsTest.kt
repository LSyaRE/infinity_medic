package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Credentials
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
    fun routeLabelDropsSelectorsAndRedacts() {
        assertEquals(
            "/clinics/{id}/patients/{document}",
            metricRoute("/clinics/{id}/(authenticate \"bearer\")/patients/{document}/(method:GET)"),
        )
        assertEquals("/clinics/1/patients/*/x", metricRoute("/clinics/1/patients/1712345678/x"))
    }
}
