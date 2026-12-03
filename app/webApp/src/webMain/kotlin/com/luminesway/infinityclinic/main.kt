package com.luminesway.infinityclinic

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        App(onTitleChange = { kotlinx.browser.document.title = it })
    }
}
