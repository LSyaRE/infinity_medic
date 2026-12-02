package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.getPlatform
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
}

class AuthApi(
    private val baseUrl: String = getPlatform().serverUrl,
    private val client: HttpClient = defaultHttpClient,
) {
    suspend fun login(email: String, password: String): AuthResult = send("/auth/login", email, password)

    suspend fun register(email: String, password: String): AuthResult = send("/auth/register", email, password)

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
            else -> AuthResult.NetworkError
        }
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AuthResult.NetworkError
    }
}
