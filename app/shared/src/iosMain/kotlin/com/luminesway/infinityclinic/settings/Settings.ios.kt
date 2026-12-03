package com.luminesway.infinityclinic.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSUserDefaults

@Composable
internal actual fun rememberSettingsStore(): SettingsStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : SettingsStore {
        override fun get(key: String): String? = defaults.stringForKey(key)
        override fun set(key: String, value: String?) =
            if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, key)
    }
}

// ponytail: iOS reads AppleLanguages at launch, so the change shows after restarting the app.
internal actual fun applyLanguage(tag: String?) {
    val defaults = NSUserDefaults.standardUserDefaults
    if (tag == null) defaults.removeObjectForKey("AppleLanguages") else defaults.setObject(listOf(tag), "AppleLanguages")
}
