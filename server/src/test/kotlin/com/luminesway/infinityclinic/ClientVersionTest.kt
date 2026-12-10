package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*

class ClientVersionTest {
    private fun ApplicationTestBuilder.app() = application { module(testDatabase()); requireClientVersion() }

    @Test
    fun missingOrOldVersionIs426() = testApplication {
        app()
        assertEquals(HttpStatusCode.UpgradeRequired, client.post("/auth/login").status)
        assertEquals(HttpStatusCode.UpgradeRequired, client.get("/clinics") { header(CLIENT_VERSION_HEADER, "0.9.0") }.status)
        assertContains(client.get("/clinics").bodyAsText(), MIN_CLIENT_VERSION)
    }

    @Test
    fun currentVersionPasses() = testApplication {
        app()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/clinics") { header(CLIENT_VERSION_HEADER, APP_VERSION) }.status)
    }

    @Test
    fun healthRootAdminAndPreflightNeedNoVersion() = testApplication {
        app()
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
        assertEquals(HttpStatusCode.OK, client.get("/").status)
        assertNotEquals(HttpStatusCode.UpgradeRequired, client.post("/admin/incidents").status)
        val preflight = client.options("/clinics") {
            header(HttpHeaders.Origin, "http://localhost:8080")
            header(HttpHeaders.AccessControlRequestMethod, "GET")
            header(HttpHeaders.AccessControlRequestHeaders, CLIENT_VERSION_HEADER)
        }
        assertEquals(HttpStatusCode.OK, preflight.status)
        assertContains(preflight.headers[HttpHeaders.AccessControlAllowHeaders].orEmpty(), CLIENT_VERSION_HEADER, ignoreCase = true)
    }
}
