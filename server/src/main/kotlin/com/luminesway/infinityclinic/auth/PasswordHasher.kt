package com.luminesway.infinityclinic.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * One-way password hashing with PBKDF2-HMAC-SHA256 and a random per-password salt.
 * Stored format: `pbkdf2$<iterations>$<base64 salt>$<base64 hash>`, so iterations can be raised later
 * without breaking existing hashes.
 */
object PasswordHasher {
    private const val ITERATIONS = 600_000 // OWASP recommendation for PBKDF2-HMAC-SHA256
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private val random = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    fun hash(password: String): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return "pbkdf2\$$ITERATIONS\$${b64.encodeToString(salt)}\$${b64.encodeToString(derive(password, salt, ITERATIONS))}"
    }

    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val expected = unb64.decode(parts[3])
        val actual = derive(password, unb64.decode(parts[2]), parts[1].toInt())
        return MessageDigest.isEqual(expected, actual) // constant-time comparison
    }

    /** PBKDF2-HMAC-SHA256, 256 bits. Also derives the key that wraps the desktop's recovery block (A14). */
    internal fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
