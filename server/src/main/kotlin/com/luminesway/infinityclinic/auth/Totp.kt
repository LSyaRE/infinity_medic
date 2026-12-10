package com.luminesway.infinityclinic.auth

import io.ktor.http.encodeURLParameter
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// R-24 (F4): TOTP (RFC 6238) on HOTP (RFC 4226) with the JDK only: HmacSHA1, 30 s, 6 digits, what every
// authenticator app expects.

private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

/** RFC 4648 Base32, uppercase and without `=` padding. */
internal fun base32Encode(bytes: ByteArray): String = buildString {
    var buffer = 0
    var bits = 0
    for (b in bytes) {
        buffer = (buffer shl 8) or (b.toInt() and 0xff)
        bits += 8
        while (bits >= 5) { append(BASE32[(buffer shr (bits - 5)) and 31]); bits -= 5 }
    }
    if (bits > 0) append(BASE32[(buffer shl (5 - bits)) and 31])
}

/** Inverse of [base32Encode]; accepts lowercase, spaces and padding. Throws on a character outside the alphabet. */
internal fun base32Decode(text: String): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    var buffer = 0
    var bits = 0
    for (c in text.uppercase()) {
        if (c.isWhitespace() || c == '=') continue
        val v = BASE32.indexOf(c).also { require(it >= 0) { "not Base32" } }
        buffer = (buffer shl 5) or v
        bits += 5
        if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xff); bits -= 8 }
    }
    return out.toByteArray()
}

/** A new TOTP secret: 20 random bytes (160 bits, RFC 4226's recommendation) in Base32. */
internal fun newTotpSecret(random: SecureRandom = SecureRandom()): String = base32Encode(ByteArray(20).also(random::nextBytes))

internal fun totpStep(nowMillis: Long): Long = nowMillis / 1000 / 30

/** The HOTP of [secret] for counter [step], zero-padded to [digits]. */
internal fun totpCode(secret: String, step: Long, digits: Int = 6): String {
    val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(base32Decode(secret), "HmacSHA1")) }
    val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array())
    val offset = hash.last().toInt() and 0x0f
    val binary = ((hash[offset].toInt() and 0x7f) shl 24) or ((hash[offset + 1].toInt() and 0xff) shl 16) or
        ((hash[offset + 2].toInt() and 0xff) shl 8) or (hash[offset + 3].toInt() and 0xff)
    var mod = 1
    repeat(digits) { mod *= 10 }
    return (binary % mod).toString().padStart(digits, '0')
}

/**
 * The step [code] matches within ±1 of [nowMillis] (a phone clock up to 30–60 s off), only if later than [lastStep]:
 * a code already used never works again. Null if none. Compared in constant time.
 */
internal fun verifyTotp(secret: String, code: String, nowMillis: Long, lastStep: Long?): Long? {
    val now = totpStep(nowMillis)
    return (now - 1..now + 1).firstOrNull { step ->
        (lastStep == null || step > lastStep) && MessageDigest.isEqual(totpCode(secret, step).toByteArray(), code.toByteArray())
    }
}

/** What an authenticator app scans or opens: issuer "Infinity Clinic", the account's e-mail, SHA1, 6 digits, 30 s. */
internal fun otpauthUri(email: String, secret: String): String =
    "otpauth://totp/Infinity%20Clinic:${email.encodeURLParameter()}?secret=$secret&issuer=Infinity%20Clinic&algorithm=SHA1&digits=6&period=30"
