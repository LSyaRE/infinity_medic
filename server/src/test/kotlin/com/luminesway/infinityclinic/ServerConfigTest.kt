package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.plugins.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlin.test.*

/** F2 T2/T3, R-23: who may call the central server from a browser, where it listens and whom it trusts for the IP. */
class ServerConfigTest {
    @Test
    fun originsAreSplitAndTrimmed() = assertEquals(
        listOf("https://app.clinica.ec", "https://www.clinica.ec"),
        webOrigins(mapOf("CLINIC_WEB_ORIGINS" to " https://app.clinica.ec ,https://www.clinica.ec"), false),
    )

    @Test
    fun plainHttpOriginIsRefused() {
        assertFailsWith<ConfigError> { webOrigins(mapOf("CLINIC_WEB_ORIGINS" to "http://app.clinica.ec"), false) }
    }

    @Test
    fun productionNeedsOrigins() {
        assertContains(assertFailsWith<ConfigError> { webOrigins(emptyMap(), false) }.message!!, "CLINIC_WEB_ORIGINS")
        assertFailsWith<ConfigError> { webOrigins(mapOf("CLINIC_WEB_ORIGINS" to " , "), false) }
    }

    @Test
    fun developmentAllowsAnyOrigin() = assertNull(webOrigins(emptyMap(), development = true))

    @Test
    fun foreignOriginGetsNoCorsHeaders() = testApplication {
        application { module(testDatabase(), origins = listOf("https://app.clinica.ec")) }
        val r = client.options("/clinics/1/patients/x") {
            header(HttpHeaders.Origin, "https://evil.example")
            header(HttpHeaders.AccessControlRequestMethod, "PUT")
        }
        assertNull(r.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun allowedOriginMayEditAndDelete() = testApplication {
        application { module(testDatabase(), origins = listOf("https://app.clinica.ec")) }
        for (method in listOf("PUT", "DELETE")) {
            val preflight = client.options("/clinics/1/patients/x") {
                header(HttpHeaders.Origin, "https://app.clinica.ec")
                header(HttpHeaders.AccessControlRequestMethod, method)
                header(HttpHeaders.AccessControlRequestHeaders, CLIENT_VERSION_HEADER)
            }
            assertEquals(HttpStatusCode.OK, preflight.status, method)
            assertEquals("https://app.clinica.ec", preflight.headers[HttpHeaders.AccessControlAllowOrigin])
            assertContains(preflight.headers[HttpHeaders.AccessControlAllowMethods].orEmpty(), method)
            assertContains(preflight.headers[HttpHeaders.AccessControlAllowHeaders].orEmpty().lowercase(), CLIENT_VERSION_HEADER.lowercase())
        }
    }

    @Test
    fun hostDefaultsToLoopback() {
        assertEquals("127.0.0.1", serverHost(null))
        assertEquals("127.0.0.1", serverHost(" "))
        assertEquals("0.0.0.0", serverHost(" 0.0.0.0 "))
    }

    @Test
    fun proxyIsTrustedOnlyWhenSaidSo() {
        assertTrue(trustProxy("true"))
        assertFalse(trustProxy(null))
        assertFalse(trustProxy("yes"))
    }

    @Test
    fun forwardedForIsIgnoredUnlessProxyIsTrusted() = testApplication {
        application {
            module(testDatabase(), trustProxy = false)
            routing { get("/ip") { call.respondText(call.request.origin.remoteHost) } }
        }
        assertNotEquals("9.9.9.9", client.get("/ip") { header(HttpHeaders.XForwardedFor, "9.9.9.9") }.bodyAsText())
    }

    @Test
    fun forwardedForIsUsedBehindTrustedProxy() = testApplication {
        application {
            module(testDatabase(), trustProxy = true)
            routing { get("/ip") { call.respondText(call.request.origin.remoteHost) } }
        }
        assertEquals("9.9.9.9", client.get("/ip") { header(HttpHeaders.XForwardedFor, "9.9.9.9") }.bodyAsText())
    }
}
