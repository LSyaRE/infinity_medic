package com.luminesway.infinityclinic.pdf

import com.luminesway.infinityclinic.confidentialFileName
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * R-40 (AM 5216 art. 33): a document with clinical information as PDF. Every page gets «CONFIDENCIAL» boxed in its
 * top margin (the box is what art. 33 asks for when the first page carries a name or ID) and, at its foot,
 * «Página X de Y · Emitido el …». [title] goes in the PDF's metadata as is, so never put a name or ID in it
 * (Disp. Gen. 1.ª). [body] writes the content top to bottom on A4 pages; pages break by themselves.
 *
 * The clinical history uses it ([com.luminesway.infinityclinic.patients.HistoryPdfService]); another document
 * (prescription, certificate) only writes its own [body]. To sign it (PAdES), load the returned bytes.
 */
fun confidentialPdf(title: String, issuedAt: Long = System.currentTimeMillis(), body: PdfWriter.() -> Unit): ByteArray =
    PDDocument().use { doc ->
        doc.documentInformation.title = title
        PdfWriter(doc).run {
            body()
            close()
        }
        val total = doc.numberOfPages
        doc.pages.forEachIndexed { i, page ->
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { it.stamp(i + 1, total, issuedAt) }
        }
        ByteArrayOutputStream().also(doc::save).toByteArray()
    }

/** Sends [pdf] as a download named by [confidentialFileName] for [kind]: nothing identifying in it (R-40). */
suspend fun ApplicationCall.respondPdf(pdf: ByteArray, kind: String) {
    response.header(
        HttpHeaders.ContentDisposition,
        ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, confidentialFileName(kind)).toString(),
    )
    respondBytes(pdf, ContentType.Application.Pdf)
}

/**
 * "03/12/2026 10:15" in Ecuador's time ([PDF_ZONE]), whatever the server's clock zone: dates on clinical documents
 * are local ones. With [time] false, only the date.
 */
fun pdfDate(millis: Long, time: Boolean = true): String =
    DateTimeFormatter.ofPattern(if (time) "dd/MM/yyyy HH:mm" else "dd/MM/yyyy").withZone(PDF_ZONE).format(Instant.ofEpochMilli(millis))

// ponytail: mainland time; Galápagos is an hour behind. Take the zone from the branch if a clinic opens there.
val PDF_ZONE: ZoneId = ZoneId.of("America/Guayaquil")

/** Writes text down the pages of a [confidentialPdf], wrapping lines and starting a new page when one fills up. */
class PdfWriter internal constructor(private val doc: PDDocument) {
    private var stream: PDPageContentStream? = null
    private var y = 0f

    /** The document's big title, at the top of the first page. */
    fun title(text: String) = write(text, BOLD, 16f, spaceBefore = 0f)

    /** A section title. */
    fun heading(text: String) = write(text, BOLD, 12f, spaceBefore = 12f)

    /** A smaller bold line that opens an entry inside a section (one consultation, one item). */
    fun subheading(text: String) = write(text, BOLD, 10f, spaceBefore = 8f)

    /** "Label: value". Nothing is written when [value] is null or blank, so optional fields need no check. */
    fun field(label: String, value: String?) {
        if (!value.isNullOrBlank()) write("$label: ${value.trim()}", REGULAR, 10f)
    }

    /** Plain text; line breaks in it are kept. */
    fun text(text: String) = write(text, REGULAR, 10f)

    private fun write(text: String, font: PDFont, size: Float, spaceBefore: Float = 0f) {
        val leading = size * 1.35f
        if (stream != null) y -= spaceBefore
        for (line in text.lines().flatMap { wrap(safe(font, it), font, size) }) {
            if (stream == null || y - leading < BOTTOM) newPage()
            y -= leading
            stream!!.run {
                beginText()
                setFont(font, size)
                newLineAtOffset(MARGIN, y)
                showText(line)
                endText()
            }
        }
    }

    // ponytail: a single word wider than the page (a long URL) runs off the edge; break it by characters if one shows up.
    private fun wrap(text: String, font: PDFont, size: Float): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ')) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && font.getStringWidth(candidate) / 1000 * size > WIDTH) {
                lines += line
                line = word
            } else line = candidate
        }
        return lines + line
    }

    private fun newPage() {
        stream?.close()
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        stream = PDPageContentStream(doc, page)
        y = TOP
    }

    internal fun close() {
        if (stream == null) newPage() // an empty body still makes one page to stamp
        stream?.close()
    }
}

/** The standard fonts only cover Latin-1 (WinAnsi): any other character (emoji, Greek…) prints as "?". */
private fun safe(font: PDFont, text: String): String = text.replace('\t', ' ').map { c ->
    if (runCatching { font.encode(c.toString()) }.isSuccess) c else '?'
}.joinToString("")

private fun PDPageContentStream.stamp(page: Int, total: Int, issuedAt: Long) {
    val width = PDRectangle.A4.width
    val label = "CONFIDENCIAL"
    val labelWidth = BOLD.getStringWidth(label) / 1000 * 12f
    val labelY = PDRectangle.A4.height - 36f
    centered(label, BOLD, 12f, labelY, labelWidth)
    addRect((width - labelWidth) / 2 - 8f, labelY - 5f, labelWidth + 16f, 20f)
    stroke()
    val footer = "Página $page de $total · Emitido el ${pdfDate(issuedAt)}"
    centered(footer, REGULAR, 8f, 28f, REGULAR.getStringWidth(footer) / 1000 * 8f)
}

private fun PDPageContentStream.centered(text: String, font: PDFont, size: Float, y: Float, textWidth: Float) {
    beginText()
    setFont(font, size)
    newLineAtOffset((PDRectangle.A4.width - textWidth) / 2, y)
    showText(text)
    endText()
}

private val REGULAR = PDType1Font(Standard14Fonts.FontName.HELVETICA)
private val BOLD = PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD)
private const val MARGIN = 50f
private val WIDTH = PDRectangle.A4.width - 2 * MARGIN
private val TOP = PDRectangle.A4.height - 64f
private const val BOTTOM = 52f
