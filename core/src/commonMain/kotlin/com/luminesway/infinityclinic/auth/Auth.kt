package com.luminesway.infinityclinic.auth

import kotlinx.serialization.Serializable

/** Body for both `POST /auth/register` and `POST /auth/login`. */
@Serializable
data class Credentials(val email: String, val password: String)

@Serializable
data class AuthResponse(val token: String, val email: String)

@Serializable
data class UserResponse(val email: String)

const val MIN_PASSWORD_LENGTH = 8

enum class CredentialsError { INVALID_EMAIL, PASSWORD_TOO_SHORT }

private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

fun normalizeEmail(email: String): String = email.trim().lowercase()

/** Shared by client (instant feedback) and server (the real gate). Null means valid. */
fun validateCredentials(email: String, password: String): CredentialsError? = when {
    !EMAIL_REGEX.matches(normalizeEmail(email)) -> CredentialsError.INVALID_EMAIL
    password.length < MIN_PASSWORD_LENGTH -> CredentialsError.PASSWORD_TOO_SHORT
    else -> null
}
