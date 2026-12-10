package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.PasswordHasher
import com.luminesway.infinityclinic.backup.WrongRecoveryPhrase
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * R-23 (A14): the local database key wrapped with a key derived from a recovery phrase the clinic keeps on paper, so
 * backups open on another computer. One line: `icrecovery1$<iterations>$<salt>$<iv>$<wrapped key>` (Base64), the key
 * wrapped with AES-256-GCM under PBKDF2-HMAC-SHA256 of the phrase. Never holds the phrase or the key in clear.
 */
object RecoveryKey {
    private const val FORMAT = "icrecovery1"
    private const val ITERATIONS = 600_000
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567" // RFC 4648 Base32
    private val AAD = "infinityclinic-recovery-v1".toByteArray()
    private val random = SecureRandom()

    /** A new phrase: 120 random bits as 24 Base32 characters in groups of 4 (`ABCD-EFGH-…`), easy to copy on paper. */
    fun newPhrase(): String {
        val bytes = ByteArray(15).also(random::nextBytes)
        val bits = bytes.joinToString("") { (it.toInt() and 0xff).toString(2).padStart(8, '0') }
        return bits.chunked(5).map { ALPHABET[it.toInt(2)] }.joinToString("").chunked(4).joinToString("-")
    }

    /** Wraps [databaseKey] (hex) with [phrase]: the line to store in `clinic.recovery`. */
    fun wrap(databaseKey: String, phrase: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val wrapped = cipher(Cipher.ENCRYPT_MODE, phrase, salt, iv, ITERATIONS).doFinal(HexFormat.of().parseHex(databaseKey))
        val b64 = Base64.getEncoder()
        return listOf(FORMAT, "$ITERATIONS", b64.encodeToString(salt), b64.encodeToString(iv), b64.encodeToString(wrapped)).joinToString("$")
    }

    /** The database key (hex) inside [block]; [WrongRecoveryPhrase] if [phrase] doesn't open it. Case, spaces and dashes don't matter. */
    fun unwrap(block: String, phrase: String): String {
        val parts = block.trim().split('$')
        require(parts.size == 5 && parts[0] == FORMAT) { "not a recovery block" }
        val b64 = Base64.getDecoder()
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, phrase, b64.decode(parts[2]), b64.decode(parts[3]), parts[1].toInt()).doFinal(b64.decode(parts[4]))
        } catch (e: AEADBadTagException) {
            throw WrongRecoveryPhrase()
        }
        return HexFormat.of().formatHex(plain)
    }

    internal fun normalized(phrase: String): String = phrase.uppercase().filter { it in 'A'..'Z' || it in '2'..'7' }

    private fun cipher(mode: Int, phrase: String, salt: ByteArray, iv: ByteArray, iterations: Int): Cipher {
        val kek = SecretKeySpec(PasswordHasher.derive(normalized(phrase), salt, iterations), "AES")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, kek, GCMParameterSpec(128, iv)); updateAAD(AAD) }
    }
}
