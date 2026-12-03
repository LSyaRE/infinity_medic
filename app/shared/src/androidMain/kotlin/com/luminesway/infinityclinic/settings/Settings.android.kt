package com.luminesway.infinityclinic.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

@Composable
internal actual fun rememberSettingsStore(): SettingsStore {
    val context = LocalContext.current
    return remember(context) {
        val prefs = context.getSharedPreferences("infinity-clinic", Context.MODE_PRIVATE)
        object : SettingsStore {
            override fun get(key: String): String? = prefs.getString(key, null)
            override fun set(key: String, value: String?) = prefs.edit().putString(key, value).apply()
        }
    }
}

private val systemLocale: Locale = Locale.getDefault()

// ponytail: only the JVM default locale changes; if Android resources keep the old language, also update the
// Activity configuration (or use AppCompatDelegate.setApplicationLocales).
internal actual fun applyLanguage(tag: String?) {
    Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: systemLocale)
}
