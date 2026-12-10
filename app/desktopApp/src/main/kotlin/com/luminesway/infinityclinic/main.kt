package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.backup.WrongRecoveryPhrase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Window
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.ui.logoPainter
import androidx.compose.ui.window.application
import java.io.File
import javax.swing.JOptionPane
import kotlin.system.exitProcess

fun main() {
    // Before any logger starts: the server's own logback.xml logs every SQL statement.
    System.setProperty("logback.configurationFile", "logback-desktop.xml")
    val db = File(localDataDir, "clinic.db")
    // R-23: the local database is encrypted. Without the key the app doesn't start, and says why.
    val key = try {
        localDatabaseKey(canCreate = !isEncryptedDatabase(db))
    } catch (e: Exception) {
        recoverKey() ?: run {
            val (title, body) = keyErrorMessage(e)
            JOptionPane.showMessageDialog(null, body, title, JOptionPane.ERROR_MESSAGE)
            exitProcess(1)
        }
    }
    // R-23: backups next to the database. A restore asked for in Settings applies here, before the database opens.
    // ponytail: assumes no other window of the app has this database open; check the port first if that happens.
    // F6, R-22: the access log's checkpoints, next to the database, signed with the key derived from the database key.
    val anchorDir = File(localDataDir, "anchor")
    val backups = LocalBackups(db.path, key, File(localDataDir, "backups"), AccessLogAnchor(anchorDir, deriveAccessLogKey(key)))
    try {
        backups.applyPendingRestore()
    } catch (e: Exception) {
        val (title, body) = restoreErrorMessage(e)
        JOptionPane.showMessageDialog(null, body, title, JOptionPane.WARNING_MESSAGE)
    }
    desktopBackups = backups
    desktopSyncKey = key // R-23: the sync state is encrypted with a key derived from it (F1 T7)
    // A12: the telemetry tells the central server whether the local access log verified on its last hourly check.
    desktopLogCheck = { clinicId -> runCatching { opsCheck(db.path, key, "$ACCESS_LOG_CHECK$clinicId") }.getOrNull() }
    // A07, R-23: a schema migration waits for a verified backup.
    val identity = newLocalIdentity()
    val started = startLocalServer(
        db.path, key = key, identity = identity, anchorDir = anchorDir,
        beforeMigrating = { backups.backUp().error?.let { error("Backup before migrating failed: $it") } },
    )
    // F1 T8, R-23: written only once this window's server holds the port. If something else holds it, the app uses it
    // only if it is another window of the app; anything else would get the password and the patients.
    if (started) {
        saveLocalIdentity(localDataDir, identity)
    } else if (!isOwnLocalServer(localDataDir, SERVER_PORT, ::httpGet)) {
        val (title, body) = localPortTakenMessage()
        JOptionPane.showMessageDialog(null, body, title, JOptionPane.ERROR_MESSAGE)
        exitProcess(1)
    }
    runApp()
}

/**
 * A14, R-23: the database is here but its key isn't (say Windows was reinstalled keeping %APPDATA%). With a
 * `clinic.recovery` beside it, asks for the recovery phrase until it opens the block, and keeps the key in the system's
 * store again. Null if there is no block, the user cancels, or the store can't keep it.
 */
private fun recoverKey(): String? {
    val block = File(localDataDir, "clinic.recovery").takeIf { it.isFile }?.readText() ?: return null
    val (title, body, wrong) = recoverKeyMessages()
    var prompt = body
    while (true) {
        val phrase = JOptionPane.showInputDialog(null, prompt, title, JOptionPane.QUESTION_MESSAGE) ?: return null
        val key = try {
            RecoveryKey.unwrap(block, phrase)
        } catch (e: WrongRecoveryPhrase) {
            prompt = "$wrong\n\n$body"
            continue
        } catch (e: IllegalArgumentException) {
            return null // not a recovery block
        }
        return runCatching { storeLocalDatabaseKey(key) }.map { key }.getOrNull()
    }
}

private fun runApp() = application {
    var title by remember { mutableStateOf(APP_TITLE) }
    Window(
        onCloseRequest = ::exitApplication,
        title = title,
        icon = logoPainter(),
    ) {
        App(onTitleChange = { title = it })
    }
}
