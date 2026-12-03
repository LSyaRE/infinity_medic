package com.luminesway.infinityclinic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Window
import com.luminesway.infinityclinic.ui.logoPainter
import androidx.compose.ui.window.application
import java.io.File

fun main() {
    // Before any logger starts: the server's own logback.xml logs every SQL statement.
    System.setProperty("logback.configurationFile", "logback-desktop.xml")
    startLocalServer(File(localDataDir, "clinic.db").path) // false: something already serves the port, the app uses it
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
