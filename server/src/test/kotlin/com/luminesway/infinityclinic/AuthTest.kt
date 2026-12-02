package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.PasswordHasher
import com.luminesway.infinityclinic.auth.UserResponse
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
        application { module() }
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
}
