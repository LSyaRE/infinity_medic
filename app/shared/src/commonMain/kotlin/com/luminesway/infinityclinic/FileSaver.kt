package com.luminesway.infinityclinic

import androidx.compose.runtime.Composable

/**
 * Remembers a function that hands bytes to the person as a file they keep: a "save as" dialog where there is one,
 * a browser download on the web. [onDone] gets whether the file was written (false if the dialog was cancelled or
 * writing failed; always true on the web, which can't tell).
 */
@Composable
internal expect fun rememberFileSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String) -> Unit
