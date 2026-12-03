package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Credentials
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals

class DemoAccountTest {
    private fun loginStatus(dev: Boolean) = run {
        var status: HttpStatusCode? = null
        testApplication {
            serverConfig { developmentMode = dev }
            application { module(testDatabase()) }
            val client = createClient { install(ContentNegotiation) { json() } }
            status = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(Credentials(DEMO_EMAIL, DEMO_PASSWORD))
            }.status
        }
        status
    }

    @Test
    fun demoAccountExistsOnlyInDevelopment() {
        assertEquals(HttpStatusCode.OK, loginStatus(dev = true))
        assertEquals(HttpStatusCode.Unauthorized, loginStatus(dev = false))
    }
}
