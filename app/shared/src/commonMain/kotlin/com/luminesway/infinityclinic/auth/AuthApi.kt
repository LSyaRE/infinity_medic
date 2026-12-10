package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.clientOutdated
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.currentServerUrl
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*

sealed interface AuthResult {
    data class Success(val session: AuthResponse) : AuthResult
    data object InvalidCredentials : AuthResult
    data object EmailTaken : AuthResult
    data object InvalidData : AuthResult
    data object NetworkError : AuthResult
    /** 429: too many failed sign-ins for this e-mail from here, or too many sign-ups from here (R-24); wait 15 minutes. */
    data object TooManyAttempts : AuthResult
    /** A06, R-12: the server answered 426, this app is older than it accepts; sets [clientOutdated]. */
    data object ClientOutdated : AuthResult
    /** F4, R-24: right password, and the account has a second factor: [AuthApi.verifyMfa] with [challenge] and a code. */
    data class MfaRequired(val challenge: String, val email: String) : AuthResult
}

/** Whether [typed] is a whole code: six digits, or a recovery code (F4). */
internal fun canSubmitMfaCode(typed: String): Boolean = normalizeMfaCode(typed).let { isTotpShape(it) || isRecoveryShape(it) }

class AuthApi(
    /** Read on every call, so a change in Settings applies at once. Sync passes the remote server's. */
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private val baseUrl get() = server()

    suspend fun login(email: String, password: String): AuthResult = send("/auth/login", email, password)

    suspend fun register(email: String, password: String): AuthResult = send("/auth/register", email, password)

    /** Closes the account; [ApiResult.Rejected] means the password was wrong. */
    suspend fun closeAccount(token: String, password: String): ApiResult<UserResponse> = apiCall {
        client.post("$baseUrl/auth/delete-account") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PasswordConfirmation(password))
        }
    }

    suspend fun profile(token: String): ApiResult<Profile> = apiCall { client.get("$baseUrl/auth/profile") { bearerAuth(token) } }

    /** [ApiResult.Rejected]: the server found it invalid (the form checks first, so rarely). */
    suspend fun saveProfile(token: String, profile: Profile): ApiResult<Profile> = apiCall {
        client.put("$baseUrl/auth/profile") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(profile)
        }
    }

    /** [ApiResult.Rejected] means the current password was wrong. Other sessions of the account end. */
    suspend fun changePassword(token: String, current: String, new: String): ApiResult<UserResponse> = apiCall {
        client.post("$baseUrl/auth/password") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(PasswordChange(current, new))
        }
    }

    /**
     * The second step of sign-in (F4, R-24): [AuthResult.Success], or [AuthResult.InvalidCredentials] for a wrong code
     * or a dead challenge (5 minutes, 5 tries), or [AuthResult.TooManyAttempts].
     */
    suspend fun verifyMfa(challenge: String, code: String): AuthResult = send("/auth/mfa", MfaLogin(challenge, code))

    /** Starts enrolling the second factor (F4): the secret for the authenticator app. */
    suspend fun setupMfa(token: String): ApiResult<MfaSetup> = apiCall { client.post("$baseUrl/auth/mfa/setup") { bearerAuth(token) } }

    /** Confirms enrollment with the app's first [code]; [ApiResult.Rejected] if it is wrong. Other sessions end. */
    suspend fun enableMfa(token: String, code: String): ApiResult<RecoveryCodes> = post(token, "/auth/mfa/enable", MfaCode(code))

    /** [ApiResult.Rejected]: wrong password or code. */
    suspend fun disableMfa(token: String, password: String, code: String): ApiResult<UserResponse> =
        post(token, "/auth/mfa/disable", MfaConfirmation(password, code))

    /** Ten new recovery codes, the old ones void; [ApiResult.Rejected]: wrong password or code. */
    suspend fun renewRecoveryCodes(token: String, password: String, code: String): ApiResult<RecoveryCodes> =
        post(token, "/auth/mfa/recovery-codes", MfaConfirmation(password, code))

    /** The signed-in account, with whether it has a second factor. */
    suspend fun me(token: String): ApiResult<UserResponse> = apiCall { client.get("$baseUrl/auth/me") { bearerAuth(token) } }

    private suspend inline fun <reified T> post(token: String, path: String, body: Any): ApiResult<T> = apiCall {
        client.post(baseUrl + path) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }

    private suspend fun send(path: String, email: String, password: String): AuthResult = send(path, Credentials(email, password))

    private suspend fun send(path: String, body: Any): AuthResult = try {
        val response = client.post(baseUrl + path) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        when (response.status) {
            HttpStatusCode.OK, HttpStatusCode.Created -> response.body<AuthResponse>().let { session ->
                session.mfaChallenge?.let { AuthResult.MfaRequired(it, session.email) } ?: AuthResult.Success(session)
            }
            HttpStatusCode.Unauthorized -> AuthResult.InvalidCredentials
            HttpStatusCode.Conflict -> AuthResult.EmailTaken
            HttpStatusCode.BadRequest -> AuthResult.InvalidData
            HttpStatusCode.TooManyRequests -> AuthResult.TooManyAttempts
            HttpStatusCode.UpgradeRequired -> {
                clientOutdated = true
                AuthResult.ClientOutdated
            }
            else -> AuthResult.NetworkError
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AuthResult.NetworkError
    }
}
