package com.luminesway.infinityclinic.settings

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.getPlatform

/** Tiny per-device key/value store: SharedPreferences, java.util.prefs, NSUserDefaults or localStorage. */
interface SettingsStore {
    fun get(key: String): String?
    fun set(key: String, value: String?)
}

@Composable
internal expect fun rememberSettingsStore(): SettingsStore

/**
 * Makes [tag] ("es", "en") the language resources resolve to; null goes back to the system language.
 * Desktop, Android and web switch at once; iOS stores it for the next launch.
 */
internal expect fun applyLanguage(tag: String?)

enum class ThemeStyle { LIGHT, DARK, CUSTOM }

val DefaultCustomColor = Color(0xFF0F6E6A)

/** User preferences, saved on this device as they change. Unset values follow the system. */
@Stable
class AppSettings(private val store: SettingsStore) {
    var language by mutableStateOf(store.get(LANGUAGE)?.takeIf { it in LANGUAGES })
        private set
    var style by mutableStateOf(store.get(STYLE)?.let { runCatching { ThemeStyle.valueOf(it) }.getOrNull() })
        private set
    var customColor by mutableStateOf(store.get(CUSTOM_COLOR)?.let(::parseHex) ?: DefaultCustomColor)
        private set
    var customDark by mutableStateOf(store.get(CUSTOM_DARK) == "true")
        private set

    /**
     * Server URL set by the user; null uses the platform default. On desktop the app always works on the server
     * inside it, and this is the server it syncs with instead.
     */
    var serverUrl by mutableStateOf(store.get(SERVER_URL))
        private set

    init { applyServerUrl() }

    fun updateServerUrl(url: String?) {
        serverUrl = url
        store.set(SERVER_URL, url)
        applyServerUrl()
    }

    private fun applyServerUrl() {
        val platform = getPlatform()
        // R-23: a plain http:// address saved by an older version is ignored, not used.
        currentServerUrl = serverUrl?.takeUnless { platform.hasLocalServer || !isAllowedServerUrl(it) } ?: platform.serverUrl
    }

    fun updateLanguage(tag: String) { language = tag; store.set(LANGUAGE, tag) }
    fun updateStyle(value: ThemeStyle) { style = value; store.set(STYLE, value.name) }
    fun updateCustomColor(color: Color) { customColor = color; store.set(CUSTOM_COLOR, color.toHex()) }
    fun updateCustomDark(dark: Boolean) { customDark = dark; store.set(CUSTOM_DARK, dark.toString()) }

    /** The branch picked in the header for clinic [clinicId] on this device; null when none is («Todas las sucursales»). */
    fun branchFor(clinicId: Long): Long? = store.get("$BRANCH$clinicId")?.toLongOrNull()
    fun updateBranch(clinicId: Long, branchId: Long?) = store.set("$BRANCH$clinicId", branchId?.toString())

    /** O3: whether «Primeros pasos» was hidden for clinic [clinicId] on this device. */
    fun firstStepsHidden(clinicId: Long): Boolean = store.get("$FIRST_STEPS_HIDDEN$clinicId") == "true"
    fun hideFirstSteps(clinicId: Long) = store.set("$FIRST_STEPS_HIDDEN$clinicId", "true")

    companion object {
        val LANGUAGES = listOf("es", "en")
        private const val LANGUAGE = "language"
        private const val STYLE = "style"
        private const val CUSTOM_COLOR = "customColor"
        private const val CUSTOM_DARK = "customDark"
        private const val SERVER_URL = "serverUrl"
        private const val BRANCH = "branch."
        private const val FIRST_STEPS_HIDDEN = "firstStepsHidden."
    }
}

val LocalAppSettings = staticCompositionLocalOf<AppSettings> { error("AppSettings not provided") }

/**
 * Changing a static local recomposes everything below it without resetting remembered state, so every
 * stringResource re-reads the language while the session, the open page and the clinic stay as they are.
 */
private val LocalAppLanguage = staticCompositionLocalOf<String?> { null }

/** Provides [settings] and applies its language to [content]. */
@Composable
fun ProvideAppSettings(settings: AppSettings, content: @Composable () -> Unit) {
    val language = settings.language
    remember(language) { applyLanguage(language) } // before the children compose with it
    CompositionLocalProvider(LocalAppSettings provides settings, LocalAppLanguage provides language, content = content)
}

/** "https://x.com" from " https://x.com/ "; null unless it is an http(s) URL with a host. */
fun normalizeServerUrl(text: String): String? {
    val url = text.trim().trimEnd('/')
    val host = url.substringAfter("://", "").substringBefore('/')
    return url.takeIf { (it.startsWith("http://") || it.startsWith("https://")) && host.isNotBlank() && ' ' !in it }
}

/** Hosts that plain http:// may reach: this computer, and this computer seen from the Android emulator. */
private val PLAIN_HTTP_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

/**
 * Whether the app may talk to [url]. R-23: data travels encrypted, so it must be https://; plain http:// only to
 * this computer (`localhost`, `127.0.0.1`) or to it from the Android emulator (`10.0.2.2`).
 */
fun isAllowedServerUrl(url: String): Boolean {
    val normalized = normalizeServerUrl(url) ?: return false
    if (normalized.startsWith("https://")) return true
    // The host is what follows any "user:pass@", so "http://localhost:@evil.com" goes to evil.com.
    val host = normalized.substringAfter("://").takeWhile { it !in "/?#" }.substringAfterLast('@').substringBefore(':')
    return host.lowercase() in PLAIN_HTTP_HOSTS
}

/** "0F6E6A" for an opaque color. */
fun Color.toHex(): String = (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** Parses "#0F6E6A" / "0f6e6a"; null if it isn't six hex digits. */
fun parseHex(text: String): Color? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6) return null
    return digits.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}
