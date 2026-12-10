package com.luminesway.infinityclinic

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
        val (title, body) = keyErrorMessage(e)
        JOptionPane.showMessageDialog(null, body, title, JOptionPane.ERROR_MESSAGE)
        exitProcess(1)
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
    // false: something already serves the port, the app uses it. A07, R-23: a schema migration waits for a verified backup.
    startLocalServer(
        db.path, key = key, anchorDir = anchorDir,
        beforeMigrating = { backups.backUp().error?.let { error("Backup before migrating failed: $it") } },
    )
    runApp()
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
