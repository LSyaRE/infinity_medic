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
        assertEquals("""{"service":"$SERVICE_NAME"}""", client.get("/health").bodyAsText())
    }

    @Test
    fun portComesFromEnvironmentOrDefault() {
        assertEquals(9091, serverPort("9091"))
        assertEquals(SERVER_PORT, serverPort(null))
        assertEquals(SERVER_PORT, serverPort("abc"))
    }
}
