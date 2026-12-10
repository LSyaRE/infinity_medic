package com.luminesway.infinityclinic.auth

import kotlinx.serialization.Serializable

/** Body for both `POST /auth/register` and `POST /auth/login`. */
@Serializable
data class Credentials(val email: String, val password: String)

/**
 * [restored]: this sign-in reopened an account closed less than a year ago, so its data is no longer erased.
 * [mfaChallenge]: the account has a second factor (R-24, F4); [token] is then empty and `POST /auth/mfa` exchanges
 * the challenge and a code for the session, within 5 minutes.
 */
@Serializable
data class AuthResponse(val token: String, val email: String, val restored: Boolean = false, val mfaChallenge: String? = null)

/** [mfaEnabled]: the account has a second factor (R-24, F4). */
@Serializable
data class UserResponse(val email: String, val mfaEnabled: Boolean = false)

/** Body for `POST /auth/delete-account`: the password again, so an unattended session can't close the account. */
@Serializable
data class PasswordConfirmation(val password: String)

/**
 * How long a closed account can be reopened before the account itself (credentials and profile) is erased.
 * R-31: its clinics, branches and patients are never erased with it; they belong to the clinic.
 */
const val ACCOUNT_RETENTION_DAYS = 365

const val MIN_PASSWORD_LENGTH = 8

enum class CredentialsError { INVALID_EMAIL, PASSWORD_TOO_SHORT }

internal val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

fun normalizeEmail(email: String): String = email.trim().lowercase()

/** Shared by client (instant feedback) and server (the real gate). Null means valid. */
fun validateCredentials(email: String, password: String): CredentialsError? = when {
    !EMAIL_REGEX.matches(normalizeEmail(email)) -> CredentialsError.INVALID_EMAIL
    password.length < MIN_PASSWORD_LENGTH -> CredentialsError.PASSWORD_TOO_SHORT
    else -> null
}
