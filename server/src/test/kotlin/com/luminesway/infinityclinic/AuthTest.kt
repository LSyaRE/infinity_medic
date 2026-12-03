package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.PasswordHasher
import com.luminesway.infinityclinic.auth.UserResponse
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.auth.PasswordChange
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlin.test.*

class AuthTest {

    @Test
    fun passwordIsHashedWithSaltAndVerifies() {
        val a = PasswordHasher.hash("secreto123")
        val b = PasswordHasher.hash("secreto123")
        assertFalse("secreto123" in a)
        assertNotEquals(a, b) // different salt each time
        assertTrue(PasswordHasher.verify("secreto123", a))
        assertFalse(PasswordHasher.verify("otra-clave", a))
    }

    @Test
    fun registerLoginAndAccessProtectedRoute() = testApplication {
        application { module(testDatabase()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        suspend fun post(path: String, email: String, password: String) = client.post(path) {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, password))
        }

        assertEquals(HttpStatusCode.BadRequest, post("/auth/register", "no-es-correo", "secreto123").status)
        assertEquals(HttpStatusCode.BadRequest, post("/auth/register", "ana@clinica.com", "corta").status)
        assertEquals(HttpStatusCode.Created, post("/auth/register", "Ana@Clinica.com", "secreto123").status)
        assertEquals(HttpStatusCode.Conflict, post("/auth/register", "ana@clinica.com", "secreto123").status)

        assertEquals(HttpStatusCode.Unauthorized, post("/auth/login", "ana@clinica.com", "incorrecta").status)
        assertEquals(HttpStatusCode.Unauthorized, post("/auth/login", "nadie@clinica.com", "secreto123").status)
        val login = post("/auth/login", "ana@clinica.com", "secreto123")
        assertEquals(HttpStatusCode.OK, login.status)
        val token = login.body<AuthResponse>().token

        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me").status)
        val me = client.get("/auth/me") { bearerAuth(token) }
        assertEquals("ana@clinica.com", me.body<UserResponse>().email)

        client.post("/auth/logout") { bearerAuth(token) }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth(token) }.status)
    }

    @Test
    fun profileIsSavedAndPasswordChangeEndsOtherSessions() = testApplication {
        application { module(testDatabase()) }
        val client = createClient { install(ContentNegotiation) { json() } }
        suspend fun post(path: String, email: String, password: String) = client.post(path) {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, password))
        }
        val token = post("/auth/register", "ana@clinica.com", "secreto123").body<AuthResponse>().token
        val other = post("/auth/login", "ana@clinica.com", "secreto123").body<AuthResponse>().token

        assertEquals(Profile(email = "ana@clinica.com"), client.get("/auth/profile") { bearerAuth(token) }.body<Profile>())
        suspend fun save(p: Profile) = client.put("/auth/profile") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(p)
        }
        assertEquals(HttpStatusCode.BadRequest, save(Profile(name = "a".repeat(81))).status)
        // The e-mail in the body is ignored: it is the sign-in and can't change here.
        val saved = save(Profile(email = "otra@x.com", name = " Ana  Torres ", title = "Odontóloga", phone = " ")).body<Profile>()
        assertEquals(Profile(email = "ana@clinica.com", name = "Ana Torres", title = "Odontóloga"), saved)

        // R-42: the professional identification is saved and read back; an invalid cédula is refused.
        assertEquals(HttpStatusCode.BadRequest, save(Profile(cedula = "1710034066")).status)
        val professional = Profile(
            email = "ana@clinica.com", name = "Ana Torres", cedula = "1710034065", profession = Profession.DENTISTRY,
            specialty = "Ortodoncia", acessRegistration = "1005-2019-2087654",
        )
        save(professional)
        assertEquals(professional, client.get("/auth/profile") { bearerAuth(token) }.body<Profile>())

        suspend fun change(current: String, new: String) = client.post("/auth/password") {
            bearerAuth(token); contentType(ContentType.Application.Json); setBody(PasswordChange(current, new))
        }
        assertEquals(HttpStatusCode.Forbidden, change("incorrecta", "nueva-clave-1").status)
        assertEquals(HttpStatusCode.BadRequest, change("secreto123", "corta").status)
        assertEquals(HttpStatusCode.OK, change("secreto123", "nueva-clave-1").status)
        assertEquals(HttpStatusCode.OK, client.get("/auth/me") { bearerAuth(token) }.status) // this session stays
        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth(other) }.status)
        assertEquals(HttpStatusCode.Unauthorized, post("/auth/login", "ana@clinica.com", "secreto123").status)
        assertEquals(HttpStatusCode.OK, post("/auth/login", "ana@clinica.com", "nueva-clave-1").status)
    }
}
