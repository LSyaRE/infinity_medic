package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.MfaCode
import com.luminesway.infinityclinic.auth.MfaSetup
import com.luminesway.infinityclinic.auth.RecoveryCodes
import com.luminesway.infinityclinic.auth.totpCode
import com.luminesway.infinityclinic.auth.totpStep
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
    return clientWith(token)
}

suspend fun HttpClient.postJson(url: String, body: Any): HttpResponse =
    post(url) { contentType(ContentType.Application.Json); setBody(body) }

suspend fun HttpClient.putJson(url: String, body: Any): HttpResponse =
    put(url) { contentType(ContentType.Application.Json); setBody(body) }

/** A JSON client that sends [token] as its session. */
fun ApplicationTestBuilder.clientWith(token: String): HttpClient = createClient {
    install(ContentNegotiation) { json() }
    defaultRequest { bearerAuth(token) }
}

/** The TOTP of [secret] now, [offset] steps away (F4). */
fun currentCode(secret: String, offset: Int = 0): String = totpCode(secret, totpStep(System.currentTimeMillis()) + offset)

/** Enrolls the signed-in [client] in the second factor with the current code: its secret and recovery codes (F4). */
suspend fun enrollMfa(client: HttpClient): Pair<String, List<String>> {
    val setup = client.post("/auth/mfa/setup").body<MfaSetup>()
    val codes = client.postJson("/auth/mfa/enable", MfaCode(currentCode(setup.secret))).body<RecoveryCodes>()
    return setup.secret to codes.codes
}

/** Registers [email] and enrolls it in the second factor: its client, secret and recovery codes (F4). */
suspend fun ApplicationTestBuilder.signUpWithMfa(email: String): Triple<HttpClient, String, List<String>> {
    val client = signUp(email)
    val (secret, codes) = enrollMfa(client)
    return Triple(client, secret, codes)
}

/** Signs [email] in with [TEST_PASSWORD]: the challenge of the second step (F4). */
suspend fun ApplicationTestBuilder.challengeFor(email: String): String =
    jsonClient().postJson("/auth/login", Credentials(email, TEST_PASSWORD)).body<AuthResponse>().mfaChallenge!!
