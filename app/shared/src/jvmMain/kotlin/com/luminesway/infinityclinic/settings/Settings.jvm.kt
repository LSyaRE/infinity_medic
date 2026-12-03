package com.luminesway.infinityclinic.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.util.Locale
import java.util.prefs.Preferences

@Composable
internal actual fun rememberSettingsStore(): SettingsStore = remember {
    val prefs = Preferences.userRoot().node("infinity-clinic")
    object : SettingsStore {
        override fun get(key: String): String? = prefs.get(key, null)
        override fun set(key: String, value: String?) = if (value == null) prefs.remove(key) else prefs.put(key, value)
    }
}

private val systemLocale: Locale = Locale.getDefault() // read before the first change

internal actual fun applyLanguage(tag: String?) {
    Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: systemLocale)
}
