package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.AuthService
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.PasswordChange
import com.luminesway.infinityclinic.auth.PasswordConfirmation
import com.luminesway.infinityclinic.auth.SESSION_IDLE
import com.luminesway.infinityclinic.auth.SESSION_MAX
import com.luminesway.infinityclinic.auth.Sessions
import com.luminesway.infinityclinic.auth.hashToken
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class SessionTest {
    private var clock = 1_000_000L
    private fun service(db: Database = testDatabase()) = AuthService(db) { clock }

    @Test
    fun tokenIsStoredHashed() {
        val db = testDatabase()
        val token = service(db).createSession("ana@clinica.com")
        val stored = transaction(db) { Sessions.selectAll().single()[Sessions.tokenHash] }
        assertNotEquals(token, stored)
        assertEquals(hashToken(token), stored)
        assertEquals(64, stored.length)
    }

    @Test
    fun sessionSurvivesANewAuthService() {
        val db = testDatabase()
        val token = service(db).createSession("ana@clinica.com")
        assertEquals("ana@clinica.com", service(db).emailForToken(token))
    }

    @Test
    fun idleSessionExpires() {
        val auth = service()
        val token = auth.createSession("ana@clinica.com")
        clock += SESSION_IDLE.inWholeMilliseconds + 1
        assertNull(auth.emailForToken(token))
    }

    @Test
    fun activeSessionSlidesUntilAbsoluteLimit() {
        val auth = service()
        val token = auth.createSession("ana@clinica.com")
        repeat(23) { clock += 29.minutes.inWholeMilliseconds; assertNotNull(auth.emailForToken(token)) } // 11 h 7 min
        clock += 1.hours.inWholeMilliseconds
        assertNull(auth.emailForToken(token)) // past 12 h even though it was active
    }

    @Test
    fun logoutPasswordChangeAndClosingEndSessions() = testApplication {
        application { module(testDatabase()) }
        val client = jsonClient()
        val a = client.postJson("/auth/register", Credentials("ana@clinica.com", TEST_PASSWORD)).body<AuthResponse>().token
        val b = client.postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).body<AuthResponse>().token
        suspend fun me(token: String) = client.get("/auth/me") { bearerAuth(token) }.status

        client.post("/auth/password") { bearerAuth(a); contentType(ContentType.Application.Json); setBody(PasswordChange(TEST_PASSWORD, "otra-clave-1")) }
        assertEquals(HttpStatusCode.Unauthorized, me(b))
        assertEquals(HttpStatusCode.OK, me(a))

        client.post("/auth/logout") { bearerAuth(a) }
        assertEquals(HttpStatusCode.Unauthorized, me(a))

        val c = client.postJson("/auth/login", Credentials("ana@clinica.com", "otra-clave-1")).body<AuthResponse>().token
        val d = client.postJson("/auth/login", Credentials("ana@clinica.com", "otra-clave-1")).body<AuthResponse>().token
        client.post("/auth/delete-account") { bearerAuth(c); contentType(ContentType.Application.Json); setBody(PasswordConfirmation("otra-clave-1")) }
        assertEquals(HttpStatusCode.Unauthorized, me(c))
        assertEquals(HttpStatusCode.Unauthorized, me(d))
    }

    @Test
    fun purgeDropsOnlyExpiredRows() {
        val auth = service()
        auth.createSession("old@clinica.com")
        clock += SESSION_MAX.inWholeMilliseconds + 1
        auth.createSession("new@clinica.com")
        assertEquals(1, auth.purgeExpiredSessions())
    }
}
