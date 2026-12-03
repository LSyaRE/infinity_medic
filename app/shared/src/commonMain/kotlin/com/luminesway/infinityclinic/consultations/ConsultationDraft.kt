package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.cie10.Diagnosis as Cie10Entry
import demo1.app.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource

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
 * [replaces] is the version being corrected (R-12), null for a new consultation.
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
) {
    /** Adds a catalog [entry] as presumptive, once per code. */
    fun withDiagnosis(entry: Cie10Entry): ConsultationDraft =
        if (diagnoses.any { it.code == entry.code }) this
        else copy(diagnoses = diagnoses + Diagnosis(entry.code, entry.title, DiagnosisKind.PRESUNTIVO))

    /**
     * What is sent. A correction keeps the original's [attendedAt][Consultation.attendedAt] and paper mark (R-26):
     * the patient was seen then, only the record changes. Unreadable vitals become null; [errors] reports them.
     */
    fun toConsultation(): Consultation = Consultation(
        reason = reason, history = history, currentIllness = currentIllness,
        vitals = Vitals(
            systolic = int(Vital.SYSTOLIC), diastolic = int(Vital.DIASTOLIC), heartRate = int(Vital.HEART_RATE),
            respiratoryRate = int(Vital.RESPIRATORY_RATE), temperature = double(Vital.TEMPERATURE),
            oxygenSaturation = int(Vital.OXYGEN_SATURATION), weightKg = double(Vital.WEIGHT), heightCm = double(Vital.HEIGHT),
        ),
        exam = exam, diagnoses = diagnoses, plan = plan,
        replacesId = replaces?.id, attendedAt = replaces?.attendedAt,
        transcribedFromPaper = replaces?.transcribedFromPaper ?: false,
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
        exam = exam.orEmpty(), diagnoses = diagnoses, plan = plan.orEmpty(), replaces = this,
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
