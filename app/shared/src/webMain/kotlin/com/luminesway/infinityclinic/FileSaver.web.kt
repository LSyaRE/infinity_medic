package com.luminesway.infinityclinic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.download
import kotlinx.coroutines.launch

@Composable
internal actual fun rememberFileSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String) -> Unit {
    val scope = rememberCoroutineScope()
    return { bytes, fileName -> scope.launch { FileKit.download(bytes, fileName); onDone(true) } }
}

// Signing needs the certificate on this computer's disk: desktop only (R-45).
@Composable
internal actual fun rememberPdfSaver(onDone: (saved: Boolean) -> Unit) = rememberFileSaver(onDone)
