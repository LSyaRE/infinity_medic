package com.luminesway.infinityclinic.auth

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.micrometer.core.instrument.Metrics
import java.security.SecureRandom
import java.util.Base64
import com.luminesway.infinityclinic.Users
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.concurrent.ConcurrentHashMap

/** Users live in the database. ponytail: sessions stay in memory, so a server restart signs everyone out. */
class AuthService(private val db: Database) {
    private val sessions = ConcurrentHashMap<String, String>() // token -> email
    private val random = SecureRandom()

    // Verified against when the email is unknown, so login takes the same time either way
    // and response timing doesn't reveal which emails are registered.
    private val dummyHash = PasswordHasher.hash("dummy-password")

    /** Returns false if the email is already registered. */
    fun register(email: String, password: String): Boolean {
        val hash = PasswordHasher.hash(password) // slow on purpose: done outside the transaction
        return transaction(db) {
            Users.insertIgnore {
                it[Users.email] = normalizeEmail(email)
                it[passwordHash] = hash
            }.insertedCount == 1
        }
    }

    /**
     * Null if the credentials are wrong. Signing in to an account closed less than a year ago (not yet erased)
     * reopens it: its data is kept again, and the response says so ([AuthResponse.restored]).
     */
    fun login(email: String, password: String): AuthResponse? {
        val normalized = normalizeEmail(email)
        val user = verifiedUser(normalized, password) ?: return null
        val restored = user[Users.deletedAt] != null
        if (restored) transaction(db) { Users.update({ Users.email eq normalized }) { it[deletedAt] = null } }
        return AuthResponse(createSession(normalized), normalized, restored)
    }

    /**
     * Closes the account if [password] is right: it can't sign in any more, its sessions end, and the account
     * (not its clinics, R-31) is erased by purgeClosedAccounts a year later. Returns false (and changes nothing) if the password is wrong.
     */
    fun closeAccount(email: String, password: String): Boolean {
        if (verifiedUser(email, password) == null) return false
        transaction(db) { Users.update({ Users.email eq email }) { it[deletedAt] = System.currentTimeMillis() } }
        sessions.values.removeAll { it == email }
        return true
    }

    fun profile(email: String): Profile = transaction(db) {
        val r = Users.selectAll().where { Users.email eq email }.single()
        Profile(
            email, r[Users.name].orEmpty(), r[Users.phone], r[Users.title], r[Users.acessRegistration], r[Users.photo],
            r[Users.cedula], r[Users.profession]?.let { p -> Profession.entries.find { it.name == p } }, r[Users.specialty],
        )
    }

    /** Saves [p] (already validated) as [email]'s profile; the e-mail itself can't change: it is the sign-in. */
    fun updateProfile(email: String, p: Profile): Profile {
        val clean = p.cleaned()
        transaction(db) {
            Users.update({ Users.email eq email }) {
                it[name] = clean.name.ifEmpty { null }
                it[phone] = clean.phone
                it[title] = clean.title
                it[acessRegistration] = clean.acessRegistration
                it[photo] = clean.photo
                it[cedula] = clean.cedula
                it[profession] = clean.profession?.name
                it[specialty] = clean.specialty
            }
        }
        return profile(email)
    }

    /**
     * Replaces the password if [current] is right, and ends the account's other sessions (someone who knew the old
     * one is signed out); [keepToken] stays signed in. False, and nothing changes, if [current] is wrong.
     */
    fun changePassword(email: String, current: String, new: String, keepToken: String?): Boolean {
        if (verifiedUser(email, current) == null) return false
        val hash = PasswordHasher.hash(new)
        transaction(db) { Users.update({ Users.email eq email }) { it[passwordHash] = hash } }
        sessions.entries.removeAll { it.value == email && it.key != keepToken }
        return true
    }

    /** The user's row if the password is right. Same work whether or not the account exists, so timing doesn't reveal it. */
    private fun verifiedUser(email: String, password: String): ResultRow? {
        val row = transaction(db) { Users.selectAll().where { Users.email eq email }.singleOrNull() }
        return row?.takeIf { PasswordHasher.verify(password, row[Users.passwordHash]) }
            ?: run { PasswordHasher.verify(password, dummyHash); null }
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
            val auth = service.login(body.email, body.password)
            if (auth == null) {
                Metrics.counter("login_failures_total").increment() // A12: no e-mail label, ever (R-46)
                return@post call.respond(HttpStatusCode.Unauthorized)
            }
            call.respond(auth)
        }
        authenticate(AUTH_BEARER) {
            get("/me") {
                call.respond(UserResponse(call.principal<UserIdPrincipal>()!!.name))
            }
            get("/profile") {
                call.respond(service.profile(call.principal<UserIdPrincipal>()!!.name))
            }
            put("/profile") {
                val email = call.principal<UserIdPrincipal>()!!.name
                val body = call.receive<Profile>()
                val errors = body.validate()
                if (errors.isNotEmpty()) call.respond(HttpStatusCode.BadRequest, errors.first().name)
                else call.respond(service.updateProfile(email, body))
            }
            // 403 for a wrong current password (not 401: the session is fine); 400 if the new one is too short.
            post("/password") {
                val email = call.principal<UserIdPrincipal>()!!.name
                val body = call.receive<PasswordChange>()
                val token = call.request.authorization()?.removePrefix("Bearer ")
                when {
                    body.new.length < MIN_PASSWORD_LENGTH -> call.respond(HttpStatusCode.BadRequest, CredentialsError.PASSWORD_TOO_SHORT.name)
                    !service.changePassword(email, body.current, body.new, token) -> call.respond(HttpStatusCode.Forbidden)
                    else -> call.respond(UserResponse(email))
                }
            }
            post("/logout") {
                call.request.authorization()?.removePrefix("Bearer ")?.let(service::logout)
                call.respond(HttpStatusCode.NoContent)
            }
            // 403, not 401, for a wrong password: the session is still good, and 401 would sign the app out.
            post("/delete-account") {
                val email = call.principal<UserIdPrincipal>()!!.name
                if (service.closeAccount(email, call.receive<PasswordConfirmation>().password)) call.respond(UserResponse(email))
                else call.respond(HttpStatusCode.Forbidden)
            }
        }
    }
}

