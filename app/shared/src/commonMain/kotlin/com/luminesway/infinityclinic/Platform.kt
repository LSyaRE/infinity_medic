package com.luminesway.infinityclinic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import com.luminesway.infinityclinic.backup.Backups
import com.luminesway.infinityclinic.sync.SyncStorage

interface Platform {
    val name: String

    /** Default base URL of the Ktor server; Settings › Server can point elsewhere ([currentServerUrl]). */
    val serverUrl: String get() = defaultServerUrl(BUILD_SERVER_URL, "http://localhost:$SERVER_PORT")

    /** Whether [serverUrl] is a server running inside the app, with its data on this computer (desktop). */
    val hasLocalServer: Boolean get() = false

    /** Where sync keeps its state; null where there is nothing local to sync (every platform but desktop). */
    val syncStorage: SyncStorage? get() = null

    /** Backups of the local database (R-23); null where there is no local database (every platform but desktop). */
    val backups: Backups? get() = null

    /**
     * Whether the local access log of the local clinic [clinicId] verified on its last hourly check (A12, R-22);
     * null if it never ran, or there is no local database (every platform but desktop).
     */
    fun localLogIntact(clinicId: Long): Boolean? = null

    /**
     * The command key as shortcut hints show it: "⌘" on Apple keyboards, "Ctrl " elsewhere, null where there is
     * usually no hardware keyboard (phones, tablets), so no hints are drawn there.
     */
    val commandKey: String? get() = "Ctrl "

    /** Browsers keep Ctrl+N (new window) and Ctrl+1–9 (tabs) for themselves, so on the web the app's own shortcuts use Alt. */
    val appKeyIsAlt: Boolean get() = false

    /**
     * Whether the system has a back of its own the app answers (A4): Android's button and gesture, iOS's edge swipe.
     * Desktop and web don't: Compose turns an Esc nobody handled into back there, and Esc keeps its own paths.
     */
    val hasSystemBack: Boolean get() = false
}

/**
 * F2 T6: the server a build goes to by default: [built] (BUILD_SERVER_URL, from `-Pclinic.serverUrl=https://…` on
 * release builds) or, in development builds without it, the platform's [fallback]. Not for the desktop, whose
 * server is always its own local one.
 */
internal fun defaultServerUrl(built: String, fallback: String): String = built.ifEmpty { fallback }

private val platform by lazy { getPlatform() }

/** Server every API call goes to: the one set in Settings › Server, else [Platform.serverUrl]. Set by AppSettings. */
var currentServerUrl by mutableStateOf(platform.serverUrl)
    internal set

/** "Ctrl K" / "⌘K" for [key] on this device, or null on touch devices. */
fun shortcutHint(key: String): String? = platform.commandKey?.let { it + key }

/** Hint for the app's own shortcuts (new patient, switch clinic): like [shortcutHint], but Alt / ⌥ on the web. */
fun appShortcutHint(key: String): String? = platform.commandKey?.let {
    if (!platform.appKeyIsAlt) it + key else if (it == "⌘") "⌥$key" else "Alt $key"
}

/** Hint for the page's main action: the app's modifier plus Shift ("Ctrl Shift N", "⌘⇧N", "Alt Shift N" on the web). */
fun pageActionHint(): String? = appShortcutHint(if (platform.commandKey == "⌘") "⇧N" else "Shift N")

/**
 * Hint for Alt/⌥+1–6 (navigation destinations), or null where it doesn't exist: touch devices, and the web, where
 * Alt+digits switch clinics.
 */
fun destinationShortcutHint(): String? = platform.commandKey?.takeIf { !platform.appKeyIsAlt }?.let { if (it == "⌘") "⌥1–6" else "Alt 1–6" }

/** Whether this platform's app shortcuts use Alt (the web): see [Platform.appKeyIsAlt]. */
val appKeyIsAlt: Boolean get() = platform.appKeyIsAlt

/** Whether Alt/⌥ with a key types a character here (Apple keyboards: ⌥1 is «¡»), so in a field it isn't a shortcut. */
val altTypes: Boolean get() = platform.commandKey == "⌘"

/** Whether [event] holds the modifier of the app's own shortcuts on this platform. */
fun isAppShortcut(event: KeyEvent): Boolean =
    if (platform.appKeyIsAlt) event.isAltPressed else event.isCtrlPressed || event.isMetaPressed

expect fun getPlatform(): Platform
