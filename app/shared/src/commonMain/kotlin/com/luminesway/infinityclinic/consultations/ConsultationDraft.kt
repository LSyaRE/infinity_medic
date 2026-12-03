package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.cie10.Diagnosis as Cie10Entry
import demo1.app.shared.generated.resources.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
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
 * seen (R-11), null for now; see [withAttendedOn]. [transcribedFromPaper] marks a visit first written on paper while
 * the system was down and typed in later (R-26); it applies to today too, the usual case of an outage.
 */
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
) {
    /**
     * R-11: the patient was seen on [day], to record a past visit. Only the day is asked, so a past one is stored at its
     * start; today means now ([now], or null on a new one so the server's clock decides). Never in the future: the
     * picker stops at today and [validate] flags it anyway.
     */
    fun withAttendedOn(day: LocalDate, now: Long, zone: TimeZone = TimeZone.currentSystemDefault()): ConsultationDraft {
        return copy(attendedAt = if (day < localDay(now, zone)) day.atStartOfDayIn(zone).toEpochMilliseconds() else now.takeIf { replaces != null })
    }

    /** Adds a catalog [entry] as presumptive, once per code. */
    fun withDiagnosis(entry: Cie10Entry): ConsultationDraft =
        if (diagnoses.any { it.code == entry.code }) this
        else copy(diagnoses = diagnoses + Diagnosis(entry.code, entry.title, DiagnosisKind.PRESUNTIVO))

    /**
     * What is sent. A correction starts from the original's [attendedAt][Consultation.attendedAt] (see [toDraft]) and
     * its paper mark (R-26): the patient was seen then, only the record changes. Unreadable vitals become null; [errors] reports them.
     */
    fun toConsultation(): Consultation = Consultation(
        reason = reason, history = history, currentIllness = currentIllness,
        vitals = Vitals(
            systolic = int(Vital.SYSTOLIC), diastolic = int(Vital.DIASTOLIC), heartRate = int(Vital.HEART_RATE),
            respiratoryRate = int(Vital.RESPIRATORY_RATE), temperature = double(Vital.TEMPERATURE),
            oxygenSaturation = int(Vital.OXYGEN_SATURATION), weightKg = double(Vital.WEIGHT), heightCm = double(Vital.HEIGHT),
        ),
        exam = exam, diagnoses = diagnoses, plan = plan,
        replacesId = replaces?.id, attendedAt = attendedAt,
        transcribedFromPaper = transcribedFromPaper,
    ).cleaned()

    /** The server's own checks ([validate]) for instant feedback, plus vitals that aren't numbers. */
    fun errors(now: Long): Set<ConsultationError> {
        val unreadable = vitals.any { (v, text) -> text.isNotBlank() && parse(v, text) == null }
        return toConsultation().validate(now) + if (unreadable) setOf(ConsultationError.VITALS_INVALID) else emptySet()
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
        transcribedFromPaper = transcribedFromPaper,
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

/** The local day of [epochMillis]: when a consultation took place, for the card and the certificate's start. */
internal fun localDay(epochMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone).date
