package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.SyncStorage
import java.io.File

class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
    // 127.0.0.1, not localhost: the local server listens on IPv4 only, and localhost may resolve to ::1 first.
    override val serverUrl = "http://127.0.0.1:$SERVER_PORT"
    override val hasLocalServer = true // desktopApp starts it before the window
    override val syncStorage = object : SyncStorage {
        override fun read(name: String): String? = File(localDataDir, name).takeIf { it.exists() }?.readText()
        override fun write(name: String, text: String) {
            // Written aside and then moved, so a crash mid-write never leaves a half file.
            val tmp = File(localDataDir, "$name.tmp").apply { writeText(text) }
            tmp.toPath().let { java.nio.file.Files.move(it, File(localDataDir, name).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        }
    }
    override val commandKey: String =
        if (System.getProperty("os.name").orEmpty().startsWith("Mac")) "⌘" else "Ctrl "
}

/** The desktop app's data on this computer: %APPDATA%\InfinityClinic on Windows, ~/.infinityclinic elsewhere. */
val localDataDir: File by lazy {
    (System.getenv("APPDATA")?.let { File(it, "InfinityClinic") } ?: File(System.getProperty("user.home"), ".infinityclinic"))
        .apply { mkdirs() }
}

actual fun getPlatform(): Platform = JVMPlatform()
