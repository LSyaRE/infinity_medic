package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.cie10.Diagnosis as Cie10Entry
import com.luminesway.infinityclinic.resources.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The vital signs the form asks for, in the order shown; [decimal] ones accept "36,8" or "36.8". */
enum class Vital(val label: StringResource, val decimal: Boolean) {
    SYSTOLIC(Res.string.vital_systolic, false),
    DIASTOLIC(Res.string.vital_diastolic, false),
    HEART_RATE(Res.string.vital_heart_rate, false),
    RESPIRATORY_RATE(Res.string.vital_respiratory_rate, false),
    TEMPERATURE(Res.string.vital_temperature, true),
    OXYGEN_SATURATION(Res.string.vital_oxygen_saturation, false),
    WEIGHT(Res.string.vital_weight, true),
    HEIGHT(Res.string.vital_height, true),
}

/**
 * What the consultation form holds while typing: vitals as text, so a half-typed value isn't lost.
 * [replaces] is the version being corrected (R-12), null for a new consultation. [attendedAt] is when the patient was
 * seen (R-11), null for now; see [withAttendedOn]. A past day is [attendedDayOnly] unless a time is typed in
 * [attendedTime] ("14:30", optional, C26), which [toConsultation] joins to it. [transcribedFromPaper] marks a visit
 * first written on paper while the system was down and typed in later (R-26); it applies to today too, the usual case of an outage.
 * A08: [uid] is made once per draft, so saving it twice (a double click, a retry after a timeout) stores one consultation.
 * Serializable for its local draft (H16, [DraftStore]), which keeps the [uid] too.
 */
@Serializable
data class ConsultationDraft(
    val reason: String = "",
    val history: String = "",
    val currentIllness: String = "",
    val vitals: Map<Vital, String> = emptyMap(),
    val exam: String = "",
    val diagnoses: List<Diagnosis> = emptyList(),
    val plan: String = "",
    val replaces: Consultation? = null,
    val attendedAt: Long? = null,
    val transcribedFromPaper: Boolean = false,
    val attendedDayOnly: Boolean = false,
    val attendedTime: String = "",
    val uid: String = newUid(),
) {
    /**
     * R-11: the patient was seen on [day], to record a past visit. A past one is stored at its start, day only, unless
     * an [attendedTime] is given (C26); today means now ([now], or null on a new one so the server's clock decides) and
     * drops any typed time. Never in the future: the picker stops at today and [validate] flags it anyway.
     */
    fun withAttendedOn(day: LocalDate, now: Long, zone: TimeZone = TimeZone.currentSystemDefault()): ConsultationDraft =
        if (day < localDay(now, zone)) copy(attendedAt = day.atStartOfDayIn(zone).toEpochMilliseconds(), attendedDayOnly = true)
        else copy(attendedAt = now.takeIf { replaces != null }, attendedDayOnly = false, attendedTime = "")

    /** Adds a catalog [entry] as presumptive, once per code. */
    fun withDiagnosis(entry: Cie10Entry): ConsultationDraft =
        if (diagnoses.any { it.code == entry.code }) this
        else copy(diagnoses = diagnoses + Diagnosis(entry.code, entry.title, DiagnosisKind.PRESUNTIVO))

    /**
     * What is sent. A correction starts from the original's [attendedAt][Consultation.attendedAt] (see [toDraft]) and
     * its paper mark (R-26): the patient was seen then, only the record changes. Unreadable vitals become null; [errors] reports them.
     * A day-only visit with a readable [attendedTime] is sent at that time of the day, in [zone] (C26).
     */
    fun toConsultation(zone: TimeZone = TimeZone.currentSystemDefault()): Consultation = Consultation(
        reason = reason, history = history, currentIllness = currentIllness,
        vitals = Vitals(
            systolic = int(Vital.SYSTOLIC), diastolic = int(Vital.DIASTOLIC), heartRate = int(Vital.HEART_RATE),
            respiratoryRate = int(Vital.RESPIRATORY_RATE), temperature = double(Vital.TEMPERATURE),
            oxygenSaturation = int(Vital.OXYGEN_SATURATION), weightKg = double(Vital.WEIGHT), heightCm = double(Vital.HEIGHT),
        ),
        exam = exam, diagnoses = diagnoses, plan = plan,
        replacesId = replaces?.id, attendedAt = timedAttendedAt(zone) ?: attendedAt,
        attendedDayOnly = attendedDayOnly && attendedAt != null && timedAttendedAt(zone) == null,
        transcribedFromPaper = transcribedFromPaper,
        uid = uid,
    ).cleaned()

    /** C26: a day-only [attendedAt] at the readable [attendedTime] of that day, in [zone]; null otherwise. */
    private fun timedAttendedAt(zone: TimeZone): Long? {
        val day = attendedAt?.takeIf { attendedDayOnly }?.let { localDay(it, zone) } ?: return null
        return parseClock(attendedTime)?.let { day.atTime(it).toInstant(zone).toEpochMilliseconds() }
    }

    /** The server's own checks ([validate]) for instant feedback, plus vitals that aren't numbers. */
    fun errors(now: Long): Set<ConsultationError> {
        val unreadable = vitals.any { (v, text) -> text.isNotBlank() && parse(v, text) == null }
        val badTime = attendedTime.isNotBlank() && parseClock(attendedTime) == null
        return toConsultation().validate(now) + setOfNotNull(
            ConsultationError.VITALS_INVALID.takeIf { unreadable }, ConsultationError.ATTENDED_TIME_INVALID.takeIf { badTime },
        )
    }

    private fun parse(v: Vital, text: String): Number? =
        text.trim().replace(',', '.').let { if (v.decimal) it.toDoubleOrNull() else it.toIntOrNull() }
    private fun int(v: Vital) = vitals[v]?.let { parse(v, it) } as? Int
    private fun double(v: Vital) = vitals[v]?.let { parse(v, it) } as? Double
}

/** Opens the form on this version to correct it (R-12): same contents, saved as a new one that replaces it. */
fun Consultation.toDraft(): ConsultationDraft {
    fun Number?.text() = this?.toString()?.removeSuffix(".0").orEmpty()
    return ConsultationDraft(
        reason = reason, history = history.orEmpty(), currentIllness = currentIllness.orEmpty(),
        vitals = mapOf(
            Vital.SYSTOLIC to vitals.systolic.text(), Vital.DIASTOLIC to vitals.diastolic.text(),
            Vital.HEART_RATE to vitals.heartRate.text(), Vital.RESPIRATORY_RATE to vitals.respiratoryRate.text(),
            Vital.TEMPERATURE to vitals.temperature.text(), Vital.OXYGEN_SATURATION to vitals.oxygenSaturation.text(),
            Vital.WEIGHT to vitals.weightKg.text(), Vital.HEIGHT to vitals.heightCm.text(),
        ),
        exam = exam.orEmpty(), diagnoses = diagnoses, plan = plan.orEmpty(), replaces = this, attendedAt = attendedAt,
        transcribedFromPaper = transcribedFromPaper, attendedDayOnly = attendedDayOnly,
    )
}

/**
 * Groups the server's list into one entry per current consultation (one nobody replaced), in the server's order:
 * the current version first, then the ones it replaced, newest to oldest (R-12).
 */
fun versionChains(all: List<Consultation>): List<List<Consultation>> {
    val byId = all.associateBy { it.id }
    return all.filter { it.replacedById == null }
        .map { current -> generateSequence(current) { it.replacesId?.let(byId::get) }.toList() }
}

/** "8:05" or "08:05" as a time of day (C26); null if blank or not one. */
internal fun parseClock(text: String): LocalTime? =
    Regex("""(\d{1,2}):(\d{2})""").matchEntire(text.trim())?.destructured?.let { (h, m) -> runCatching { LocalTime(h.toInt(), m.toInt()) }.getOrNull() }

/** The local day of [epochMillis]: when a consultation took place, for the card and the certificate's start. */
internal fun localDay(epochMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone).date
