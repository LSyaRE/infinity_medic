package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*

/** The password every test account registers with. */
const val TEST_PASSWORD = "secreto123"

/** A client of the test application that sends and reads JSON, without a session. */
fun ApplicationTestBuilder.jsonClient(): HttpClient = createClient { install(ContentNegotiation) { json() } }

/** Registers [email] with [TEST_PASSWORD] (one `POST /auth/register`) and returns a JSON client that sends its token. */
suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient {
    val token = jsonClient().postJson("/auth/register", Credentials(email, TEST_PASSWORD)).body<AuthResponse>().token
    return createClient {
        install(ContentNegotiation) { json() }
        defaultRequest { bearerAuth(token) }
    }
}

suspend fun HttpClient.postJson(url: String, body: Any): HttpResponse =
    post(url) { contentType(ContentType.Application.Json); setBody(body) }

suspend fun HttpClient.putJson(url: String, body: Any): HttpResponse =
    put(url) { contentType(ContentType.Application.Json); setBody(body) }
