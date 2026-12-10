package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.backup.Backups
import com.luminesway.infinityclinic.sync.SyncStorage
import com.sun.jna.platform.win32.Crypt32Util
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.backup_restore_failed_body
import com.luminesway.infinityclinic.resources.backup_restore_failed_title
import com.luminesway.infinityclinic.resources.local_key_error_body
import com.luminesway.infinityclinic.resources.local_key_error_title
import com.luminesway.infinityclinic.resources.local_key_recover_body
import com.luminesway.infinityclinic.resources.local_key_recover_title
import com.luminesway.infinityclinic.resources.local_key_recover_wrong
import com.luminesway.infinityclinic.resources.local_port_taken_body
import com.luminesway.infinityclinic.resources.local_port_taken_title
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import java.io.File
import java.security.SecureRandom
import java.util.HexFormat

class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
    // 127.0.0.1, not localhost: the local server listens on IPv4 only, and localhost may resolve to ::1 first.
    override val serverUrl = "http://127.0.0.1:$SERVER_PORT"
    override val hasLocalServer = true // desktopApp starts it before the window
    // R-23 (F1 T7): encrypted; none until desktopApp sets the key, so nothing is ever written in plain text.
    override val syncStorage: SyncStorage? get() = desktopSyncKey?.let { EncryptedSyncStorage(localDataDir, it) }
    override val backups get() = desktopBackups
    override fun localLogIntact(clinicId: Long) = desktopLogCheck?.invoke(clinicId)
    override val commandKey: String =
        if (System.getProperty("os.name").orEmpty().startsWith("Mac")) "⌘" else "Ctrl "
}

/** The desktop app's data on this computer: %APPDATA%\InfinityClinic on Windows, ~/.infinityclinic elsewhere. */
val localDataDir: File by lazy {
    (System.getenv("APPDATA")?.let { File(it, "InfinityClinic") } ?: File(System.getProperty("user.home"), ".infinityclinic"))
        .apply { mkdirs() }
}

actual fun getPlatform(): Platform = JVMPlatform()

/** Set by desktopApp before the window opens: the local server keeps the backups, and this module can't see it. */
var desktopBackups: Backups? = null

/** Set by desktopApp before the window opens: reads the local server's hourly access-log check (A12); this module can't see it. */
var desktopLogCheck: ((clinicId: Long) -> Boolean?)? = null

/** Set by desktopApp before the window opens: the local database's key, from which the sync state's is derived. */
var desktopSyncKey: String? = null

/** The localized text that tells the user a restore asked for in Settings failed, and the data was left as it was. */
fun restoreErrorMessage(e: Throwable): Pair<String, String> = runBlocking {
    getString(Res.string.backup_restore_failed_title) to getString(Res.string.backup_restore_failed_body, e.message.orEmpty())
}

/**
 * R-23: the key that encrypts the local database, as 64 hex chars (256 random bits). Made on first start and kept by
 * the operating system, never as plain text: a DPAPI-protected file on Windows, the keychain on macOS, Secret Service
 * (`secret-tool`) on Linux.
 *
 * A new key is made only when [canCreate] (no encrypted database yet): if the key of an existing one can't be read,
 * this fails instead of replacing it, which would lock the data out for good.
 *
 * @throws IllegalStateException if there is no key store, or the key can't be read; [keyErrorMessage] explains it.
 */
fun localDatabaseKey(canCreate: Boolean): String {
    val (read, _) = keyStore()
    read()?.takeIf { it.isNotEmpty() }?.let { return it }
    check(canCreate) { "the key of the encrypted database could not be read from the system's key store" }
    return HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) }).also(::storeLocalDatabaseKey)
}

/**
 * A14, R-23: keeps [key] in the system's key store, as [localDatabaseKey] does with a new one; used when the key was
 * recovered with the clinic's recovery phrase. Throws if the store can't keep it.
 */
fun storeLocalDatabaseKey(key: String) {
    val (read, write) = keyStore()
    check(runCatching { write(key) }.getOrDefault(false) && read() == key) { "this computer has no usable key store" }
}

/** How this system's key store reads the key (null if there is none) and writes it (false if it can't). */
private fun keyStore(): Pair<() -> String?, (String) -> Boolean> {
    val os = System.getProperty("os.name").orEmpty()
    return when {
        os.startsWith("Windows") -> {
            val file = File(localDataDir, "clinic.key")
            Pair(
                { file.takeIf { it.exists() }?.let { String(Crypt32Util.cryptUnprotectData(it.readBytes())) } },
                { key: String -> file.writeBytes(Crypt32Util.cryptProtectData(key.toByteArray())); true },
            )
        }
        // ponytail: the key goes in `security`'s arguments for a moment; use the Keychain API via JNA if that matters.
        os.startsWith("Mac") -> Pair(
            { runTool("security", "find-generic-password", "-a", KEY_ACCOUNT, "-s", KEY_SERVICE, "-w") },
            { key: String -> runTool("security", "add-generic-password", "-a", KEY_ACCOUNT, "-s", KEY_SERVICE, "-w", key) != null },
        )
        else -> Pair(
            { runTool("secret-tool", "lookup", "service", KEY_SERVICE) },
            { key: String -> runTool("secret-tool", "store", "--label=$APP_TITLE", "service", KEY_SERVICE, input = key) != null },
        )
    }
}

/** The localized text that tells the user why [localDatabaseKey] failed, for a dialog before the window opens. */
fun keyErrorMessage(e: Throwable): Pair<String, String> = runBlocking {
    getString(Res.string.local_key_error_title) to getString(Res.string.local_key_error_body, e.message.orEmpty())
}

/** A14: the localized title, text and wrong-phrase text of the dialog that asks for the recovery phrase on start. */
fun recoverKeyMessages(): Triple<String, String, String> = runBlocking {
    Triple(getString(Res.string.local_key_recover_title), getString(Res.string.local_key_recover_body), getString(Res.string.local_key_recover_wrong))
}

/** F1 T8, R-23: the localized text for when another program holds [SERVER_PORT], for a dialog before quitting. */
fun localPortTakenMessage(): Pair<String, String> = runBlocking {
    getString(Res.string.local_port_taken_title, SERVER_PORT) to getString(Res.string.local_port_taken_body)
}

private const val KEY_SERVICE = "InfinityClinic"
private const val KEY_ACCOUNT = "clinic.db"

/** Runs a command-line tool; its trimmed output, or null if it is missing or fails. */
private fun runTool(vararg command: String, input: String? = null): String? = try {
    val process = ProcessBuilder(*command).start()
    process.outputStream.use { if (input != null) it.write(input.toByteArray()) }
    val out = process.inputStream.bufferedReader().readText().trim()
    out.takeIf { process.waitFor() == 0 }
} catch (e: java.io.IOException) {
    null
}
