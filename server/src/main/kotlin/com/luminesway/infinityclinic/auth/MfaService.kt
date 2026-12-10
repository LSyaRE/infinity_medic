package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.incidents.OPERATOR_TOKEN_HEADER
import java.security.MessageDigest
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

/** F4, R-24: an account's recovery codes, as SHA-256 hex of the normalized code; [usedAt] once spent. */
object MfaRecoveryCodes : Table("mfa_recovery_codes") {
    val email = varchar("email", 320)
    val hash = varchar("hash", 64)
    val usedAt = long("used_at").nullable()
    override val primaryKey = PrimaryKey(email, hash)
}

/** F4, R-24: what happened to an account's second factor, insert only. Account data, no clinical data (R-46). */
object AuthEvents : Table("auth_events") {
    val id = long("id").autoIncrement()
    val at = long("at")
    val email = varchar("email", 320)
    val event = varchar("event", 24)
    override val primaryKey = PrimaryKey(id)
}

enum class AuthEvent { MFA_ENABLED, MFA_DISABLED, MFA_CODES_RENEWED, MFA_RECOVERY_USED, MFA_FAILED, MFA_RESET }

/** How long the challenge of a sign-in waits for its code, and how many wrong codes it takes. */
private val CHALLENGE_TTL = 5.minutes
private const val CHALLENGE_ATTEMPTS = 5
private const val RECOVERY_CODE_COUNT = 10

/**
 * The TOTP second factor of the accounts (R-24, F4): enrollment, the codes that check it, single-use recovery codes
 * and the 5-minute challenge between the password and the code at sign-in. Required per clinic only by the central
 * server (D4, see [com.luminesway.infinityclinic.clinics.ClinicService]).
 */
class MfaService(private val db: Database, private val auth: AuthService, private val now: () -> Long = System::currentTimeMillis) {
    private val random = SecureRandom()

    private data class Challenge(val email: String, val expiresAt: Long, var attempts: Int = 0)

    // ponytail: in memory; a restart only asks for the password again. Move to the sessions table if the server runs as several instances.
    private val challenges = ConcurrentHashMap<String, Challenge>()

    /** Starts (or restarts) enrollment: a new pending secret, which [enable] confirms. */
    fun setup(email: String): MfaSetup {
        val secret = newTotpSecret(random)
        transaction(db) { Users.update({ Users.email eq email }) { it[mfaPendingSecret] = secret } }
        return MfaSetup(secret, otpauthUri(email, secret))
    }

    /**
     * Confirms enrollment with a [code] of the pending secret: returns the ten recovery codes (shown once) and ends
     * the account's other sessions, all but [keepToken] (a stolen laptop is signed out). Null if the code is wrong.
     * The step of [code] counts as used, so it can't sign in afterwards.
     */
    fun enable(email: String, code: String, keepToken: String?): RecoveryCodes? {
        val codes = transaction(db) {
            val pending = Users.selectAll().where { Users.email eq email }.singleOrNull()?.get(Users.mfaPendingSecret) ?: return@transaction null
            val step = verifyTotp(pending, normalizeMfaCode(code), now(), lastStep = null) ?: return@transaction null
            Users.update({ Users.email eq email }) {
                it[mfaSecret] = pending
                it[mfaPendingSecret] = null
                it[mfaEnabledAt] = now()
                it[mfaLastStep] = step
            }
            newRecoveryCodes(email).also { record(email, AuthEvent.MFA_ENABLED) }
        } ?: return null
        auth.endSessions(email, except = keepToken)
        return codes
    }

    fun isEnabled(email: String): Boolean = transaction(db) {
        Users.selectAll().where { (Users.email eq email) and Users.mfaSecret.isNotNull() }.any()
    }

    /**
     * Whether [code] is a valid TOTP (never one already used) or an unused recovery code of [email], spending it.
     * Conditional updates, so two requests with the same code can't both pass.
     */
    fun checkCode(email: String, code: String): Boolean {
        val typed = normalizeMfaCode(code)
        val ok = transaction(db) {
            val user = Users.selectAll().where { Users.email eq email }.singleOrNull() ?: return@transaction false
            val secret = user[Users.mfaSecret] ?: return@transaction false
            when {
                isTotpShape(typed) -> {
                    val step = verifyTotp(secret, typed, now(), user[Users.mfaLastStep]) ?: return@transaction false
                    Users.update({ (Users.email eq email) and (Users.mfaLastStep.isNull() or (Users.mfaLastStep less step)) }) {
                        it[mfaLastStep] = step
                    } == 1
                }
                isRecoveryShape(typed) -> {
                    val spent = MfaRecoveryCodes.update({
                        (MfaRecoveryCodes.email eq email) and (MfaRecoveryCodes.hash eq hashToken(typed)) and MfaRecoveryCodes.usedAt.isNull()
                    }) { it[usedAt] = now() } == 1
                    if (spent) record(email, AuthEvent.MFA_RECOVERY_USED)
                    spent
                }
                else -> false
            }
        }
        if (!ok) transaction(db) { record(email, AuthEvent.MFA_FAILED) }
        return ok
    }

    /** Removes the second factor if [password] and [code] are right. */
    fun disable(email: String, password: String, code: String): Boolean {
        if (!auth.passwordMatches(email, password) || !checkCode(email, code)) return false
        transaction(db) { clear(email); record(email, AuthEvent.MFA_DISABLED) }
        return true
    }

    /** Ten new recovery codes, the old ones void, if [password] and [code] are right; null otherwise. */
    fun renewCodes(email: String, password: String, code: String): RecoveryCodes? {
        if (!auth.passwordMatches(email, password) || !checkCode(email, code)) return null
        return transaction(db) { newRecoveryCodes(email).also { record(email, AuthEvent.MFA_CODES_RENEWED) } }
    }

    /**
     * The operator's reset for someone who lost both phone and codes: no second factor and no sessions. Identity is
     * checked outside the system first (docs/operacion/incidentes.md). False if the account doesn't exist.
     */
    fun reset(email: String): Boolean {
        val found = transaction(db) {
            Users.selectAll().where { Users.email eq email }.any().also { if (it) { clear(email); record(email, AuthEvent.MFA_RESET) } }
        }
        if (found) auth.endSessions(email)
        return found
    }

    /** A sign-in's second step: a random token that [exchange] trades with a code for a session, within 5 minutes. */
    fun challenge(email: String): String {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        val at = now()
        challenges.values.removeIf { it.expiresAt < at }
        challenges[token] = Challenge(email, at + CHALLENGE_TTL.inWholeMilliseconds)
        return token
    }

    /** The e-mail of a live [challenge], or null if it is unknown, expired or spent its attempts. */
    fun challengeEmail(challenge: String): String? =
        challenges[challenge]?.takeIf { it.expiresAt >= now() && it.attempts < CHALLENGE_ATTEMPTS }?.email
            ?: run { challenges.remove(challenge); null }

    /**
     * The session for [challenge] if [code] is right (the challenge is then spent); null if not, which counts an
     * attempt: the fifth wrong one kills the challenge.
     */
    fun exchange(challenge: String, code: String): String? {
        val c = challenges[challenge] ?: return null
        val email = challengeEmail(challenge) ?: return null
        if (checkCode(email, code)) {
            challenges.remove(challenge)
            return auth.createSession(email)
        }
        synchronized(c) { if (++c.attempts >= CHALLENGE_ATTEMPTS) challenges.remove(challenge) }
        return null
    }

    private fun clear(email: String) {
        Users.update({ Users.email eq email }) {
            it[mfaSecret] = null
            it[mfaPendingSecret] = null
            it[mfaEnabledAt] = null
            it[mfaLastStep] = null
        }
        MfaRecoveryCodes.deleteWhere { MfaRecoveryCodes.email eq email }
    }

    /** Replaces [email]'s recovery codes with ten new ones (inside a transaction), stored hashed. */
    private fun newRecoveryCodes(email: String): RecoveryCodes {
        val codes = List(RECOVERY_CODE_COUNT) {
            val raw = String(CharArray(10) { RECOVERY_ALPHABET[random.nextInt(RECOVERY_ALPHABET.length)] })
            "${raw.take(5)}-${raw.drop(5)}"
        }
        MfaRecoveryCodes.deleteWhere { MfaRecoveryCodes.email eq email }
        MfaRecoveryCodes.batchInsert(codes) { code ->
            this[MfaRecoveryCodes.email] = email
            this[MfaRecoveryCodes.hash] = hashToken(normalizeMfaCode(code))
        }
        return RecoveryCodes(codes)
    }

    private fun record(email: String, event: AuthEvent) {
        AuthEvents.insert {
            it[at] = now()
            it[AuthEvents.email] = email
            it[AuthEvents.event] = event.name
        }
    }
}

/**
 * `POST /admin/mfa-reset` (body [UserResponse] with the e-mail): the operator, with [operatorToken] in
 * [OPERATOR_TOKEN_HEADER], removes the second factor of someone who lost phone and codes, and ends their sessions.
 * 404 without a configured token or for an unknown account. Outside `authenticate`, like `/admin/incidents`.
 */
fun Route.mfaResetRoute(mfa: MfaService, operatorToken: String?) {
    post("/admin/mfa-reset") {
        val expected = operatorToken?.takeIf { it.isNotBlank() } ?: return@post call.respond(HttpStatusCode.NotFound)
        val sent = call.request.headers[OPERATOR_TOKEN_HEADER].orEmpty()
        if (!MessageDigest.isEqual(sent.toByteArray(), expected.toByteArray())) return@post call.respond(HttpStatusCode.Unauthorized)
        val email = normalizeEmail(call.receive<UserResponse>().email)
        call.respond(if (mfa.reset(email)) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }
}

/**
 * `POST /auth/mfa` (the second step of sign-in, no session yet) and the enrollment routes of a signed-in account
 * (R-24, F4). [throttle] is the one of `/auth/login`: wrong codes lock the pair like wrong passwords.
 */
fun Route.mfaRoutes(mfa: MfaService, throttle: LoginThrottle) {
    route("/auth/mfa") {
        post {
            val body = call.receive<MfaLogin>()
            val address = call.request.origin.remoteHost
            // The dead challenge first: after its fifth wrong code it answers 401, not the 429 of the lock it caused.
            val email = mfa.challengeEmail(body.challenge) ?: return@post call.respond(HttpStatusCode.Unauthorized)
            if (throttle.isLocked(email, address)) return@post call.respond(HttpStatusCode.TooManyRequests)
            val token = mfa.exchange(body.challenge, body.code)
            if (token == null) {
                throttle.recordFailure(email, address)
                call.respond(HttpStatusCode.Unauthorized)
            } else {
                throttle.recordSuccess(email, address)
                call.respond(AuthResponse(token, email))
            }
        }
        authenticate(AUTH_BEARER) {
            post("/setup") {
                val email = call.principal<UserIdPrincipal>()!!.name
                if (mfa.isEnabled(email)) call.respond(HttpStatusCode.Conflict) else call.respond(mfa.setup(email))
            }
            post("/enable") {
                val email = call.principal<UserIdPrincipal>()!!.name
                val token = call.request.authorization()?.removePrefix("Bearer ")
                val codes = mfa.enable(email, call.receive<MfaCode>().code, keepToken = token)
                if (codes == null) call.respond(HttpStatusCode.BadRequest) else call.respond(codes)
            }
            // 403, not 401, for a wrong password or code: the session is fine, and 401 would sign the app out.
            post("/disable") {
                val email = call.principal<UserIdPrincipal>()!!.name
                val body = call.receive<MfaConfirmation>()
                // The account, like /auth/password and /auth/delete-account (the app's apiCall reads a body, not 204).
                if (mfa.disable(email, body.password, body.code)) call.respond(UserResponse(email, mfaEnabled = false))
                else call.respond(HttpStatusCode.Forbidden)
            }
            post("/recovery-codes") {
                val email = call.principal<UserIdPrincipal>()!!.name
                val body = call.receive<MfaConfirmation>()
                call.respond(mfa.renewCodes(email, body.password, body.code) ?: return@post call.respond(HttpStatusCode.Forbidden))
            }
        }
    }
}
