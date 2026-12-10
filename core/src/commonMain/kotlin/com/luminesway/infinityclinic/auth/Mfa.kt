package com.luminesway.infinityclinic.auth

import kotlinx.serialization.Serializable

/**
 * R-24 (F4): the second factor of an account is a TOTP (RFC 6238, 30 s, 6 digits, SHA1) from an authenticator app,
 * plus ten single-use recovery codes. The central server requires it per clinic (D4, see
 * [com.luminesway.infinityclinic.clinics.requiresMfa]); the desktop's local server never does (R-23).
 */

/** Answer of `POST /auth/mfa/setup`: the pending [secret] (Base32) and the same as an `otpauth://` URI for the app. */
@Serializable
data class MfaSetup(val secret: String, val otpauthUri: String)

/** Body of `POST /auth/mfa`: the [challenge] `/auth/login` returned and the TOTP or recovery [code]. */
@Serializable
data class MfaLogin(val challenge: String, val code: String)

/** Body of `POST /auth/mfa/enable`: the first code of the app, proving it holds the pending secret. */
@Serializable
data class MfaCode(val code: String)

/** Body of `POST /auth/mfa/disable` and `/auth/mfa/recovery-codes`: password and a code, so a left-open session can't. */
@Serializable
data class MfaConfirmation(val password: String, val code: String)

/** Ten fresh single-use recovery codes (`xxxxx-xxxxx`), shown once: the server keeps only their hashes. */
@Serializable
data class RecoveryCodes(val codes: List<String>)

/** Body of the 403 the central server answers when a clinic requires a second factor the account hasn't enabled (D4). */
const val MFA_REQUIRED = "MFA_REQUIRED"

/** Recovery codes use the lowercase Base32 alphabet (RFC 4648), so 0/1/8/9 are never confused with letters. */
const val RECOVERY_ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"

/** What was typed, without spaces or dashes and in lowercase: how both kinds of code are compared. */
fun normalizeMfaCode(typed: String): String = typed.filterNot { it.isWhitespace() || it == '-' }.lowercase()

/** Six digits, after [normalizeMfaCode]: a TOTP. */
fun isTotpShape(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }

/** Ten [RECOVERY_ALPHABET] characters, after [normalizeMfaCode]: a recovery code. */
fun isRecoveryShape(code: String): Boolean = normalizeMfaCode(code).let { c -> c.length == 10 && c.all { it in RECOVERY_ALPHABET } }
