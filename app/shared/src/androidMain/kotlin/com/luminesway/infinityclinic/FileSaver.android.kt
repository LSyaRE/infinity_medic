package com.luminesway.infinityclinic

import androidx.compose.runtime.*
import org.jetbrains.compose.resources.StringResource
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Same on JVM, Android and iOS: FileKit's saver exists everywhere but the web, which downloads instead.
@Composable
internal actual fun rememberFileSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String) -> Unit {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val launcher = rememberFileSaverLauncher(FileKitDialogSettings.createDefault(), onError = { onDone(false) }) { file ->
        val bytes = pending
        pending = null
        if (file == null || bytes == null) onDone(false)
        else scope.launch {
            val saved = try {
                file.write(bytes)
                true
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                false
            }
            onDone(saved)
        }
    }
    return { bytes, fileName ->
        pending = bytes
        launcher.launch(fileName.substringBeforeLast('.'), fileName.substringAfterLast('.', "").ifEmpty { null })
    }
}

// Signing needs the certificate on this computer's disk: desktop only (R-45).
@Composable
internal actual fun rememberPdfSaver(onDone: (saved: Boolean) -> Unit): (ByteArray, String, StringResource) -> Unit {
    val save = rememberFileSaver(onDone)
    return { bytes, fileName, _ -> save(bytes, fileName) }
}
