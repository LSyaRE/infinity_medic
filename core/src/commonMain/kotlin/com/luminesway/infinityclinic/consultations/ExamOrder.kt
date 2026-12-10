package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ScanProblem
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.scannedFileProblem
import kotlinx.serialization.Serializable

/** What an [ExamOrder] asks for: laboratory (MSP form 010) or imaging (form 012). */
enum class ExamKind { LAB, IMAGING }

enum class ExamOrderStatus {
    /** An order in force. */
    SOLICITADA,

    /** A record that annuls the order [ExamOrder.replacesId] points at; it carries no exams. */
    ANULADA,
}

/**
 * A laboratory or imaging order written during the consultation [consultationId] (forms 010 / 012).
 *
 * [items] are free text, one exam each (D-F9-2: no official catalogue yet), at most [MAX_EXAM_ITEMS] of
 * [MAX_EXAM_ITEM] characters; [indication] is the clinical reason and is required. [diagnosis] is copied by the server
 * from the consultation, with its coding system and version (R-13).
 *
 * R-12: never edited nor deleted. Annulling is a new record with [status] ANULADA whose [replacesId] points at the
 * order; the server fills the original's [replacedById]. The result is attached once ([resultAt], [resultBy]) and
 * never replaced. R-11: [authorEmail], [createdAt] and [issuer] are the server's. R-21: only the health chain reads
 * them, and only [ordersExams] staff order or annul them.
 */
@Serializable
data class ExamOrder(
    val consultationId: Long,
    val kind: ExamKind = ExamKind.LAB,
    val items: List<String> = emptyList(),
    val indication: String = "",
    val diagnosis: Diagnosis? = null,
    val status: ExamOrderStatus = ExamOrderStatus.SOLICITADA,
    val replacesId: Long? = null,
    // Filled in by the server:
    val id: Long = 0,
    val clinicId: Long = 0,
    val document: String = "",
    val authorEmail: String = "",
    val authorName: String? = null,
    val createdAt: Long = 0,
    val replacedById: Long? = null,
    val issuer: Issuer? = null,
    val resultAt: Long? = null,
    val resultBy: String? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
)

/**
 * The scanned result of an order, [data] in Base64: PNG, JPEG or PDF up to [MAX_EXAM_RESULT_BYTES] ([examResultErrors]).
 * Attached once, never replaced (R-12); [uploadedBy] and [uploadedAt] are the server's (R-11). Only [data] is sent.
 */
@Serializable
data class ExamResult(val data: String, val uploadedBy: String = "", val uploadedAt: Long = 0)

enum class ExamOrderError {
    NO_ITEMS, TOO_MANY_ITEMS, ITEM_TOO_LONG, INDICATION_REQUIRED, INDICATION_TOO_LONG, ORIGINAL_REQUIRED, RESULT_INVALID, RESULT_TOO_BIG,
}

const val MAX_EXAM_ITEMS = 30
const val MAX_EXAM_ITEM = 120
const val MAX_EXAM_INDICATION = 1000

/** Same limit as a scanned consent: a few pages. */
const val MAX_EXAM_RESULT_BYTES = MAX_CONSENT_ATTACHMENT_BYTES

/** Trimmed texts, blank exams dropped. */
fun ExamOrder.cleaned(): ExamOrder = copy(items = items.map { it.trim() }.filter { it.isNotEmpty() }, indication = indication.trim())

/**
 * Shared by the app (instant feedback) and the server (the real gate). An ANULADA record only needs the order it
 * annuls; a SOLICITADA one needs 1 to [MAX_EXAM_ITEMS] exams and the clinical indication, and annuls nothing.
 */
fun ExamOrder.validate(): Set<ExamOrderError> = buildSet {
    if (status == ExamOrderStatus.ANULADA) {
        if (replacesId == null) add(ExamOrderError.ORIGINAL_REQUIRED)
        return@buildSet
    }
    if (replacesId != null) add(ExamOrderError.ORIGINAL_REQUIRED)
    if (items.none { it.isNotBlank() }) add(ExamOrderError.NO_ITEMS)
    if (items.size > MAX_EXAM_ITEMS) add(ExamOrderError.TOO_MANY_ITEMS)
    if (items.any { it.trim().length > MAX_EXAM_ITEM }) add(ExamOrderError.ITEM_TOO_LONG)
    if (indication.isBlank()) add(ExamOrderError.INDICATION_REQUIRED)
    if (indication.trim().length > MAX_EXAM_INDICATION) add(ExamOrderError.INDICATION_TOO_LONG)
}

/** The scanned result: PNG, JPEG or PDF by its magic bytes, at most [MAX_EXAM_RESULT_BYTES]. */
fun examResultErrors(bytes: ByteArray?): Set<ExamOrderError> = when (scannedFileProblem(bytes, MAX_EXAM_RESULT_BYTES)) {
    ScanProblem.INVALID -> setOf(ExamOrderError.RESULT_INVALID)
    ScanProblem.TOO_BIG -> setOf(ExamOrderError.RESULT_TOO_BIG)
    null -> emptySet()
}

/** Whether the account [email] may annul this order: its author or the clinic's administrator, as with prescriptions. */
fun ExamOrder.mayBeAnnulledBy(email: String, isClinicAdmin: Boolean): Boolean =
    isClinicAdmin || authorEmail.equals(email, ignoreCase = true)

/**
 * D-F9-1: who orders exams: the professions that [prescribe][prescribes]. No verified rule limits it; it is a product
 * decision to review. Anyone who sees clinical data may attach a result. The server enforces it (R-21).
 */
val StaffType.ordersExams: Boolean
    get() = prescribes
