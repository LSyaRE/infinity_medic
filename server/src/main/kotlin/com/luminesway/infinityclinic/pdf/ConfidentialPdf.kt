package com.luminesway.infinityclinic.pdf

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.clinics.Province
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
import org.jetbrains.exposed.v1.core.ResultRow
import java.io.ByteArrayOutputStream
import java.text.Normalizer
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
 *
 * R-44: every date on it, the footer's included, is in [zone]: pass [branchZone] of the branch it is issued for, so a
 * branch in Galápagos doesn't print the next day near midnight. In [body], write dates with [PdfWriter.date].
 */
fun confidentialPdf(
    title: String,
    issuedAt: Long = System.currentTimeMillis(),
    zone: ZoneId = PDF_ZONE,
    body: PdfWriter.() -> Unit,
): ByteArray =
    PDDocument().use { doc ->
        doc.documentInformation.title = title
        val writer = PdfWriter(doc, zone)
        writer.run {
            body()
            close()
        }
        val total = doc.numberOfPages
        doc.pages.forEachIndexed { i, page ->
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { it.stamp(i + 1, total, writer.date(issuedAt)) }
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

/** Mainland Ecuador's time (UTC-5): the default for documents, and the zone of every branch not in Galápagos. */
val PDF_ZONE: ZoneId = ZoneId.of("America/Guayaquil")

/** Galápagos' time (UTC-6), an hour behind [PDF_ZONE]. */
val GALAPAGOS_ZONE: ZoneId = ZoneId.of("Pacific/Galapagos")

/**
 * R-44: the time zone of [branch] (any row with [Branches] columns, or null), for the dates of its documents:
 * [GALAPAGOS_ZONE] when its [Branches.province] is Galápagos, else [PDF_ZONE]. A branch made before provinces existed
 * (C32) has none: then its city or address is read, and naming the province or one of its towns means Galápagos;
 * accents and case don't matter.
 */
// ponytail: the keyword guess stays only for branches with no province yet; drop it once every branch has one.
fun branchZone(branch: ResultRow?): ZoneId {
    branch?.getOrNull(Branches.province)?.let { return if (it == Province.GALAPAGOS.name) GALAPAGOS_ZONE else PDF_ZONE }
    val place = listOfNotNull(branch?.getOrNull(Branches.city), branch?.getOrNull(Branches.address)).joinToString(" ")
    val plain = Normalizer.normalize(place, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
    return if (GALAPAGOS_PLACES.any { it in plain }) GALAPAGOS_ZONE else PDF_ZONE
}

private val GALAPAGOS_PLACES = listOf("galapagos", "puerto ayora", "baquerizo", "villamil", "floreana", "velasco ibarra")

/** Writes text down the pages of a [confidentialPdf], wrapping lines and starting a new page when one fills up. */
class PdfWriter internal constructor(
    private val doc: PDDocument,
    /** Where every date of the document is taken (R-44): see [confidentialPdf]. */
    val zone: ZoneId,
) {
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

    /**
     * "03/12/2026 10:15" in [zone], whatever the server's clock zone: dates on clinical documents are local ones
     * (R-44). With [time] false, only the date.
     */
    fun date(millis: Long, time: Boolean = true): String =
        DateTimeFormatter.ofPattern(if (time) "dd/MM/yyyy HH:mm" else "dd/MM/yyyy").withZone(zone).format(Instant.ofEpochMilli(millis))

    /** Plain text; line breaks in it are kept. */
    fun text(text: String) = write(text, REGULAR, 10f)

    /**
     * A dashed line across the page with "Recortar por aquí" in the middle, without a page break: where a tear-off
     * part starts (R-43, the prescription's indications for the patient).
     */
    fun cutLine() {
        val label = " Recortar por aquí "
        val size = 8f
        val dash = REGULAR.getStringWidth("- ") / 1000 * size
        val dashes = "- ".repeat(((WIDTH - REGULAR.getStringWidth(label) / 1000 * size) / 2 / dash).toInt()).trim()
        write("$dashes$label$dashes", REGULAR, size, spaceBefore = 16f)
    }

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

private fun PDPageContentStream.stamp(page: Int, total: Int, issuedAt: String) {
    val width = PDRectangle.A4.width
    val label = "CONFIDENCIAL"
    val labelWidth = BOLD.getStringWidth(label) / 1000 * 12f
    val labelY = PDRectangle.A4.height - 36f
    centered(label, BOLD, 12f, labelY, labelWidth)
    addRect((width - labelWidth) / 2 - 8f, labelY - 5f, labelWidth + 16f, 20f)
    stroke()
    val footer = "Página $page de $total · Emitido el $issuedAt"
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
