package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.cie10.Cie10
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes

/** Whether a diagnosis is still a hypothesis or confirmed (R-10). */
enum class DiagnosisKind { PRESUNTIVO, DEFINITIVO }

/**
 * One diagnosis of a [Consultation]. R-13: stored with its coding [system] and [version], so a later move to CIE‑11
 * never has to guess what an old code meant. Only codes found by [Cie10.find] are accepted.
 */
@Serializable
data class Diagnosis(
    val code: String,
    val description: String,
    val kind: DiagnosisKind,
    val system: String = Cie10.SYSTEM,
    val version: String = Cie10.VERSION,
)

/** Vital signs; every one optional (R-10). Pressure in mmHg, temperature in °C, saturation in %, weight kg, height cm. */
@Serializable
data class Vitals(
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val heartRate: Int? = null,
    val respiratoryRate: Int? = null,
    val temperature: Double? = null,
    val oxygenSaturation: Int? = null,
    val weightKg: Double? = null,
    val heightCm: Double? = null,
)

/**
 * A consultation (form 002) of one patient ([clinicId] + [document]). Only the fields R-10 lists; the rest of the
 * 002 waits until `historia-clinica §3` is verified.
 *
 * R-12: never edited nor deleted. A correction is a new consultation whose [replacesId] points at the one it
 * corrects; the original stays, and the server fills in its [replacedById].
 * R-11: [authorEmail] and [createdAt] are set by the server (the signed-in account and its clock), whatever is sent
 * (a desktop sync of the account's own record keeps its original time: [SYNC_CREATED_AT_HEADER]);
 * [authorName] is the author's profile name when listed (null if they have none).
 * R-26: [attendedAt] is when the patient was really seen (a paper record typed in later sets it and
 * [transcribedFromPaper]); null means [createdAt]. Times are epoch millis.
 * R-11 (C26): a past visit may be recorded with its day only; then [attendedDayOnly] is set, [attendedAt] is that
 * day's start, and screens and PDFs show the day without a time (never a made-up 00:00).
 */
@Serializable
data class Consultation(
    val reason: String,
    val history: String? = null,
    val currentIllness: String? = null,
    val vitals: Vitals = Vitals(),
    val exam: String? = null,
    val diagnoses: List<Diagnosis> = emptyList(),
    val plan: String? = null,
    val replacesId: Long? = null,
    val attendedAt: Long? = null,
    val transcribedFromPaper: Boolean = false,
    val attendedDayOnly: Boolean = false,
    // Filled in by the server:
    val id: Long = 0,
    val clinicId: Long = 0,
    val document: String = "",
    val branchId: Long? = null,
    val authorEmail: String = "",
    val authorName: String? = null,
    val createdAt: Long = 0,
    val replacedById: Long? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
) {
    /** Trimmed texts, blanks as null, and each diagnosis with the catalog's code spelling ("j069" -> "J06.9"). */
    fun cleaned(): Consultation {
        fun String?.orNull() = this?.trim()?.ifEmpty { null }
        return copy(
            reason = reason.trim(), history = history.orNull(), currentIllness = currentIllness.orNull(),
            exam = exam.orNull(), plan = plan.orNull(),
            diagnoses = diagnoses.map { d ->
                val entry = Cie10.find(d.code)
                d.copy(code = entry?.code ?: d.code.trim(), description = d.description.trim().ifEmpty { entry?.title.orEmpty() })
            },
        )
    }
}

/** [ATTENDED_TIME_INVALID] is the app's only (a time typed that isn't one); the server gets the time already parsed. */
enum class ConsultationError { REASON_REQUIRED, DIAGNOSIS_UNKNOWN, ATTENDED_IN_FUTURE, VITALS_INVALID, ATTENDED_TIME_INVALID }

/** How far ahead of [now] [Consultation.attendedAt] may be, for a device clock slightly off. */
val ATTENDED_AT_CLOCK_SKEW = 5.minutes

/**
 * S05, R-11: the header a desktop sync sends when it copies a record (consultation, prescription, rest certificate,
 * consent or its scan) its own account made on another server: the original creation time, epoch millis. The server
 * keeps it instead of its clock only for the signed-in account's own records and never in the future (beyond
 * [ATTENDED_AT_CLOCK_SKEW]); it notes apart when the copy really arrived.
 */
const val SYNC_CREATED_AT_HEADER = "X-Sync-Created-At"

/**
 * Shared by the app (instant feedback) and the server (the real gate). [now] is the checker's clock, epoch millis.
 * A diagnosis must be a CIE‑10 2018 code of the catalog (R-13); vitals must be physically possible.
 * [Consultation.attendedAt] is compared as an instant, not as a day, so the app and the server agree whatever their
 * time zones (a past day picked in Galápagos is stored at its start there, still before now on the mainland).
 */
fun Consultation.validate(now: Long): Set<ConsultationError> = buildSet {
    if (reason.isBlank()) add(ConsultationError.REASON_REQUIRED)
    if (diagnoses.any { it.system != Cie10.SYSTEM || it.version != Cie10.VERSION || Cie10.find(it.code) == null }) {
        add(ConsultationError.DIAGNOSIS_UNKNOWN)
    }
    if (attendedAt != null && attendedAt > now + ATTENDED_AT_CLOCK_SKEW.inWholeMilliseconds) add(ConsultationError.ATTENDED_IN_FUTURE)
    if (!vitals.isPlausible()) add(ConsultationError.VITALS_INVALID)
}

// Wide ranges: they only catch typos (a 0 or an extra digit), never question a real reading.
private fun Vitals.isPlausible(): Boolean =
    systolic.inRange(40..300) && diastolic.inRange(20..200) && heartRate.inRange(20..300) &&
        respiratoryRate.inRange(4..100) && oxygenSaturation.inRange(30..100) &&
        (temperature == null || temperature in 25.0..45.0) && (weightKg == null || weightKg in 0.2..500.0) &&
        (heightCm == null || heightCm in 20.0..260.0)

private fun Int?.inRange(range: IntRange) = this == null || this in range
