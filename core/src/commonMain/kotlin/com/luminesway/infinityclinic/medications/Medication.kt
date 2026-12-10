package com.luminesway.infinityclinic.medications

import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.foldForSearch
import kotlinx.serialization.Serializable

/** Longest text of any [Medication] field. */
const val MAX_MEDICATION_TEXT = 80

/**
 * An entry of a clinic's medication catalog: what a prescriber picks to fill a prescription item.
 *
 * R-65: the catalog holds no dose nor frequency; those are decided per patient when prescribing. R-43/R-12: a
 * prescription copies the entry's data into its own item, so editing or hiding an entry never changes a prescription
 * already issued. [hidden] entries stay for the record but are not offered. [antimicrobial] marks the 3-day validity.
 *
 * [id], [clinicId], [updatedAt] and [uid] are the server's; [uid] is the identity across servers (never changed once stored).
 */
@Serializable
data class Medication(
    val genericName: String,
    val brandName: String? = null,
    val concentration: String,
    val form: String,
    val route: String,
    val unit: String,
    val antimicrobial: Boolean = false,
    val id: Long = 0,
    val clinicId: Long = 0,
    val hidden: Boolean = false,
    val updatedAt: Long = 0,
    val uid: String? = null,
) {
    /** Trimmed texts, a blank brand as null. */
    fun cleaned(): Medication = copy(
        genericName = genericName.trim(), brandName = brandName?.trim()?.ifEmpty { null },
        concentration = concentration.trim(), form = form.trim(), route = route.trim(), unit = unit.trim(),
    )
}

enum class MedicationError { INCOMPLETE, TOO_LONG, DUPLICATE }

/** Shared by the app and the server. [MedicationError.DUPLICATE] is not checked here: only the server sees the whole catalog. */
fun Medication.validate(): Set<MedicationError> = buildSet {
    if (listOf(genericName, concentration, form, route, unit).any { it.isBlank() }) add(MedicationError.INCOMPLETE)
    if (listOfNotNull(genericName, brandName, concentration, form, route, unit).any { it.length > MAX_MEDICATION_TEXT }) add(MedicationError.TOO_LONG)
}

/** What makes two entries the same medicine (generic name, concentration and form), ignoring case, accents and edge spaces. */
fun Medication.matchKey(): String = foldForSearch("$genericName|$concentration|$form").trim()

/** Whether the editable content is equal, ignoring the server's [Medication.id], [Medication.clinicId], [Medication.updatedAt] and [Medication.uid]; used by sync. */
fun Medication.sameContent(other: Medication): Boolean =
    genericName == other.genericName && brandName == other.brandName && concentration == other.concentration &&
        form == other.form && route == other.route && unit == other.unit && antimicrobial == other.antimicrobial &&
        hidden == other.hidden

/** Whether every word of [query] is in the generic or brand name, ignoring case and accents. */
fun Medication.matches(query: String): Boolean {
    val haystack = foldForSearch("$genericName ${brandName.orEmpty()}")
    return foldForSearch(query).split(' ').filter { it.isNotEmpty() }.all { it in haystack }
}

/** Only prescribers (LOS art. 168) and the clinic's administrator edit the catalog. */
val Clinic.editsMedications: Boolean get() = myStaffType.prescribes || isAdmin
