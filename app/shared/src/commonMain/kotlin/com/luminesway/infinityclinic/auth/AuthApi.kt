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
}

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

    private suspend fun send(path: String, email: String, password: String): AuthResult = try {
        val response = client.post(baseUrl + path) {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, password))
        }
        when (response.status) {
            HttpStatusCode.OK, HttpStatusCode.Created -> AuthResult.Success(response.body())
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
