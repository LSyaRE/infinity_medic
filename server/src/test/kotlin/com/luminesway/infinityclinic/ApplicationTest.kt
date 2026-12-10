package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

class ApplicationTest {

    @Test
    fun testRoot() = testApplication {
        application {
            module(testDatabase())
        }
        val response = client.get("/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("Hello, Ktor!", response.bodyAsText())
    }

    @Test
    fun healthIdentifiesTheService() = testApplication {
        application {
            module(testDatabase())
        }
        assertEquals("""{"service":"$SERVICE_NAME","version":"$APP_VERSION"}""", client.get("/health").bodyAsText())
    }

    @Test
    fun theWebAppMayEditAndDelete() = testApplication {
        application { module(testDatabase()) }
        for (method in listOf("PUT", "DELETE")) {
            val preflight = client.options("/clinics/1/patients/x") {
                header(HttpHeaders.Origin, "http://localhost:8080")
                header(HttpHeaders.AccessControlRequestMethod, method)
            }
            assertEquals(HttpStatusCode.OK, preflight.status, method)
            assertContains(preflight.headers[HttpHeaders.AccessControlAllowMethods].orEmpty(), method)
        }
    }

    @Test
    fun portComesFromEnvironmentOrDefault() {
        assertEquals(9091, serverPort("9091"))
        assertEquals(SERVER_PORT, serverPort(null))
        assertEquals(SERVER_PORT, serverPort("abc"))
    }
}
