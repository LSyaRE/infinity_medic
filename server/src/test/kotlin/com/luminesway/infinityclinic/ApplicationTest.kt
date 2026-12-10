package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.*

class ApplicationTest {

    @Test
    fun centralServerHasNoLocalIdentityRoute() = testApplication {
        application { module(testDatabase()) }
        assertEquals(HttpStatusCode.NotFound, client.get(LOCAL_IDENTITY_PATH).status)
    }

    @Test
    fun localServerAnswersItsIdentity() = testApplication {
        application { module(testDatabase(), localIdentity = "secreto") }
        assertEquals("secreto", client.get(LOCAL_IDENTITY_PATH).bodyAsText())
    }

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
        val health = Json.decodeFromString<HealthResponse>(client.get("/health").bodyAsText())
        assertEquals(SERVICE_NAME, health.service)
        assertEquals(APP_VERSION, health.version)
        UUID.fromString(health.epoch) // A09: the database's epoch, for syncs to notice a restore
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
