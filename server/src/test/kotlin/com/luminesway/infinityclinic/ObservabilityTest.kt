package com.luminesway.infinityclinic

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ObservabilityTest {
    @Test
    fun patientDocumentsNeverReachTheLog() {
        assertEquals("/clinics/3/patients/*", redactedPath("/clinics/3/patients/1712345678"))
        assertEquals("/clinics/3/patients/*/consultations", redactedPath("/clinics/3/patients/1712345678/consultations"))
        assertEquals("/clinics/3/patients", redactedPath("/clinics/3/patients"))
        assertEquals("/auth/login", redactedPath("/auth/login"))
    }

    @Test
    fun sqlIsNotLoggedByDefault() {
        assertFalse(LoggerFactory.getLogger("Exposed").isDebugEnabled)
        assertFalse(LoggerFactory.getLogger("ROOT").isTraceEnabled)
    }

    @Test
    fun anUnexpectedErrorAnswers500WithoutDetails() = testApplication {
        application {
            installObservability()
            routing { get("/boom") { error("secret 1712345678") } }
        }
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertFalse("1712345678" in response.bodyAsText())
    }
}
