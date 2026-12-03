package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.auth.EMAIL_REGEX
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/** Biological sex: drives clinical reference ranges and dosing, not identity. */
enum class Sex { FEMALE, MALE }

val BLOOD_TYPES = listOf("O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-")

/**
 * A patient as the server stores it and the apps show it. The ID document is the unique key within a clinic.
 * [branchId] is the branch that registered it (sent by the app); [branchName] is filled in by the server.
 */
@Serializable
data class PatientSummary(
    val name: String,
    val document: String,
    val birthDate: LocalDate,
    val phone: String? = null,
    val email: String? = null,
    val sex: Sex? = null,
    val address: String? = null,
    val emergencyName: String? = null,
    val emergencyRelation: String? = null,
    val emergencyPhone: String? = null,
    val bloodType: String? = null,
    val allergies: String? = null,
    val conditions: String? = null,
    val medications: String? = null,
    val branchId: Long? = null,
    val branchName: String? = null,
    /** The clinic it belongs to, filled in by the server: in a shared list it may be another clinic of the owner. */
    val clinicId: Long = 0,
) {
    /** Age today, always derived from the birth date so it never goes stale. */
    val age: Int get() = ageOn(today())

    /** Completed years on [date]: one less if this year's birthday hasn't arrived yet. */
    fun ageOn(date: LocalDate): Int {
        val years = date.year - birthDate.year
        val birthdayPassed = date.month > birthDate.month ||
            (date.month == birthDate.month && date.day >= birthDate.day)
        return if (birthdayPassed) years else years - 1
    }

    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

    /** Trimmed, single-spaced name; blank optional fields become null. What gets stored. */
    fun cleaned(): PatientSummary {
        fun String?.orNull() = this?.trim()?.ifEmpty { null }
        return copy(
            name = cleanName(name), document = document.trim(),
            phone = phone.orNull(), email = email.orNull(), address = address.orNull(),
            emergencyName = emergencyName.orNull(), emergencyRelation = emergencyRelation.orNull(),
            emergencyPhone = emergencyPhone.orNull(), bloodType = bloodType.orNull(),
            allergies = allergies.orNull(), conditions = conditions.orNull(), medications = medications.orNull(),
        )
    }
}

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** "  ana   torres " -> "ana torres": trimmed, single spaces. */
fun cleanName(name: String): String = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

enum class PatientError {
    NAME_REQUIRED, DOCUMENT_REQUIRED, DOCUMENT_TAKEN, BIRTH_DATE_REQUIRED, BIRTH_DATE_FUTURE,
    SEX_REQUIRED, EMAIL_INVALID, BLOOD_TYPE_INVALID, BRANCH_REQUIRED,
}

/** Shared by the app (instant feedback, every problem at once) and the server (the real gate). */
fun validateNewPatient(
    name: String,
    document: String,
    birthDate: LocalDate?,
    sex: Sex?,
    email: String,
    existingDocuments: Set<String>,
    today: LocalDate,
    bloodType: String? = null,
    branchId: Long? = null,
    branchIds: Set<Long> = emptySet(),
): Set<PatientError> = buildSet {
    if (cleanName(name).isEmpty()) add(PatientError.NAME_REQUIRED)
    when {
        document.isBlank() -> add(PatientError.DOCUMENT_REQUIRED)
        document.trim() in existingDocuments -> add(PatientError.DOCUMENT_TAKEN)
    }
    when {
        birthDate == null -> add(PatientError.BIRTH_DATE_REQUIRED)
        birthDate > today -> add(PatientError.BIRTH_DATE_FUTURE)
    }
    if (sex == null) add(PatientError.SEX_REQUIRED)
    if (email.isNotBlank() && !EMAIL_REGEX.matches(email.trim())) add(PatientError.EMAIL_INVALID)
    if (bloodType != null && bloodType !in BLOOD_TYPES) add(PatientError.BLOOD_TYPE_INVALID)
    // A clinic with branches must say which one registers the patient; one without has nothing to pick.
    if (branchIds.isNotEmpty() && branchId !in branchIds) add(PatientError.BRANCH_REQUIRED)
}

fun PatientSummary.validate(existingDocuments: Set<String>, today: LocalDate, branchIds: Set<Long> = emptySet()): Set<PatientError> =
    validateNewPatient(name, document, birthDate, sex, email.orEmpty(), existingDocuments, today, bloodType, branchId, branchIds)
