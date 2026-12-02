package com.luminesway.infinityclinic.auth

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

// ponytail: in-memory users and sessions, lost on restart. Move to the database when one is added.
class AuthService {
    private val users = ConcurrentHashMap<String, String>() // email -> password hash
    private val sessions = ConcurrentHashMap<String, String>() // token -> email
    private val random = SecureRandom()

    // Verified against when the email is unknown, so login takes the same time either way
    // and response timing doesn't reveal which emails are registered.
    private val dummyHash = PasswordHasher.hash("dummy-password")

    /** Returns false if the email is already registered. */
    fun register(email: String, password: String): Boolean =
        users.putIfAbsent(normalizeEmail(email), PasswordHasher.hash(password)) == null

    /** Returns a session token, or null if the credentials are wrong. */
    fun login(email: String, password: String): String? {
        val normalized = normalizeEmail(email)
        val hash = users[normalized]
        val ok = PasswordHasher.verify(password, hash ?: dummyHash) && hash != null
        return if (ok) createSession(normalized) else null
    }

    fun createSession(email: String): String {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        sessions[token] = normalizeEmail(email)
        return token
    }

    fun emailForToken(token: String): String? = sessions[token]

    fun logout(token: String) {
        sessions.remove(token)
    }
}

const val AUTH_BEARER = "auth-bearer"

fun AuthenticationConfig.installBearer(service: AuthService) {
    bearer(AUTH_BEARER) {
        authenticate { credential -> service.emailForToken(credential.token)?.let(::UserIdPrincipal) }
    }
}

fun Route.authRoutes(service: AuthService) {
    route("/auth") {
        post("/register") {
            val body = call.receive<Credentials>()
            val error = validateCredentials(body.email, body.password)
            when {
                error != null -> call.respond(HttpStatusCode.BadRequest, error.name)
                !service.register(body.email, body.password) -> call.respond(HttpStatusCode.Conflict)
                else -> call.respond(HttpStatusCode.Created, AuthResponse(service.createSession(body.email), normalizeEmail(body.email)))
            }
        }
        post("/login") {
            val body = call.receive<Credentials>()
            val token = service.login(body.email, body.password)
                ?: return@post call.respond(HttpStatusCode.Unauthorized)
            call.respond(AuthResponse(token, normalizeEmail(body.email)))
        }
        authenticate(AUTH_BEARER) {
            get("/me") {
                call.respond(UserResponse(call.principal<UserIdPrincipal>()!!.name))
            }
            post("/logout") {
                call.request.authorization()?.removePrefix("Bearer ")?.let(service::logout)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

