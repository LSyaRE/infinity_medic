package com.luminesway.infinityclinic.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.browser.localStorage

@Composable
internal actual fun rememberSettingsStore(): SettingsStore = remember {
    object : SettingsStore {
        override fun get(key: String): String? = localStorage.getItem(key)
        override fun set(key: String, value: String?) =
            if (value == null) localStorage.removeItem(key) else localStorage.setItem(key, value)
    }
}

/** index.html makes navigator.languages answer window.__customLocale when it is set. */
internal actual fun applyLanguage(tag: String?) = setCustomLocale(tag)

private fun setCustomLocale(tag: String?): Unit = js("{ window.__customLocale = tag; }")
