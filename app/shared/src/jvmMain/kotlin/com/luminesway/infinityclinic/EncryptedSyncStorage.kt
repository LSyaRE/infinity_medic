package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.SyncStorage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * F1 T7 (R-23): the desktop's sync state in [dir], encrypted with AES-256-GCM, since its merge base holds patient
 * data. The key is derived from [databaseKey] (HMAC-SHA256 with a fixed label), so the same key never encrypts two
 * things. A file without the [PREFIX] is from before this and is read, then rewritten encrypted. A file that doesn't
 * decrypt throws instead of reading as missing: missing would start the sync state over.
 */
class EncryptedSyncStorage(private val dir: File, databaseKey: String) : SyncStorage {
    private val key = SecretKeySpec(
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(HexFormat.of().parseHex(databaseKey), "HmacSHA256")) }
            .doFinal("infinityclinic-sync-storage".toByteArray()),
        "AES",
    )
    private val random = SecureRandom()

    override fun read(name: String): String? {
        val raw = File(dir, name).takeIf { it.exists() }?.readText() ?: return null
        if (!raw.startsWith(PREFIX)) return raw.also { write(name, it) }
        val bytes = Base64.getDecoder().decode(raw.removePrefix(PREFIX))
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_BYTES)) }
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
        } catch (e: java.security.GeneralSecurityException) {
            throw IllegalStateException("the sync state $name could not be decrypted", e)
        }
    }

    override fun write(name: String, text: String) {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        val sealed = PREFIX + Base64.getEncoder().encodeToString(iv + cipher.doFinal(text.toByteArray()))
        // Written aside and then moved, so a crash mid-write never leaves a half file.
        val tmp = File(dir, "$name.tmp").apply { writeText(sealed) }
        Files.move(tmp.toPath(), File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        const val PREFIX = "ICSYNC1:"
        const val IV_BYTES = 12
    }
}
