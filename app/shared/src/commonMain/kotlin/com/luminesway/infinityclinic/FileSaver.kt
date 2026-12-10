package com.luminesway.infinityclinic

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource

/**
 * Remembers a function that hands bytes to the person as a file they keep: a "save as" dialog where there is one,
 * a browser download on the web. [onDone] gets whether the file was written (false if the dialog was cancelled or
 * writing failed; always true on the web, which can't tell).
 */
@Composable
internal expect fun rememberFileSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String) -> Unit

/**
 * [rememberFileSaver] for PDFs: on the desktop it first offers to sign the PDF with the person's own certificate
 * (R-45, PAdES); elsewhere it just saves. Any PDF document gets signing by saving through this one.
 * The returned function also takes `document`, what the PDF is said as in a sentence («la receta», `pdf_doc_*`): the
 * sign dialog names it in its title, since the file name says nothing (R-40).
 */
@Composable
internal expect fun rememberPdfSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String, document: StringResource) -> Unit
