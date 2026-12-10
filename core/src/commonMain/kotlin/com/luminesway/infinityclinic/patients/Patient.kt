package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.auth.EMAIL_REGEX
import com.luminesway.infinityclinic.isValidCedula
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.todayIn
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/** Biological sex: drives clinical reference ranges and dosing, not identity. */
enum class Sex { FEMALE, MALE }

/**
 * R-02: the kind of ID [PatientSummary.document] is. A [CEDULA] must pass its check digit ([isValidCedula]); a patient
 * [SIN_DOCUMENTO] (without an ID document) gets a temporary code of exactly 17 digits instead ([isTemporaryCode]).
 * R-43: a controlled prescription is refused for a [SIN_DOCUMENTO] patient.
 */
enum class DocumentType { CEDULA, PASAPORTE, REFUGIADO, SIN_DOCUMENTO }

/**
 * R-02 (AM 115 art. 10): whether [document] has the shape of the temporary code of a patient without an ID document:
 * exactly 17 digits. Only checked for a [DocumentType.SIN_DOCUMENTO] patient; the number alone doesn't tell the type.
 */
// ponytail: only length and digits are checked; the code's internal structure (AM 4934) isn't validated until that text is read.
fun isTemporaryCode(document: String): Boolean = document.length == 17 && document.all { it in '0'..'9' }

val BLOOD_TYPES = listOf("O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-")

/** Longest surname or given name accepted, per field. */
const val MAX_NAME_PART = 60

/**
 * A patient as the server stores it and the apps show it. The ID document is the unique key within a clinic.
 * [branchId] is the branch that registered it (sent by the app); [branchName] is filled in by the server.
 *
 * R-01: surnames and given names go in separate fields, as on the cédula. [nameNeedsReview] marks patients from
 * before that split: their old full name sits whole in [firstName] until someone fills in the surnames.
 *
 * R-02/R-03: [document] is the clinical record number, of kind [documentType]. A null [documentType] marks a patient
 * from before the type existed whose document isn't a valid cédula: the record asks for it to be completed.
 *
 * R-06: minors and patients marked [legallyIncapable] have a legal representative (name, cédula, relation, phone):
 * who signs for them (AM 5316). Identification data, not clinical: it stays in [withoutClinical].
 *
 * R-08: a [catastrophic] (or rare) disease patient is shown by [document] instead of name: see [displayLabel].
 *
 * R-32: [contactErasedAt] is when the patient last had their contact erased on request (see [CONTACT_FIELDS]).
 */
@Serializable
data class PatientSummary(
    val firstSurname: String,
    val firstName: String,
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
    val secondSurname: String? = null,
    val middleName: String? = null,
    val nameNeedsReview: Boolean = false,
    val documentType: DocumentType? = null,
    val legallyIncapable: Boolean = false,
    val representativeName: String? = null,
    val representativeDocument: String? = null,
    val representativeRelation: String? = null,
    val representativePhone: String? = null,
    /**
     * R-08: has a catastrophic or rare disease (HIV/AIDS, active tuberculosis, cancer...). Clinical: stored with the
     * clinical data (R-14) and only set by the health chain (R-21), but kept by [withoutClinical] so reception's lists
     * hide the name too. The document they see in its place already tells as much.
     */
    val catastrophic: Boolean = false,
    /**
     * R-32: when (epoch millis) the patient's latest erasure request removed their contact, by this server's clock;
     * null if never. Filled in by the server, never stored from what an app sends. Sync uses it so a copy made before
     * the request doesn't bring the contact back.
     */
    val contactErasedAt: Long? = null,
    /**
     * R-06, R-02 (F3): the kind of ID [representativeDocument] is: a cédula, passport or refugee card. Null, as on
     * records from before F3, means a cédula.
     */
    val representativeDocumentType: DocumentType? = null,
    /**
     * A16 (R-03): the patient's identity, the same on every server, while [document] can be corrected. Made by the app
     * that registers the patient (A08's newUid), or by the server if missing; never changed once stored.
     */
    val uid: String? = null,
    /**
     * A10 (R-11): who last changed it (identification or clinical, R-14) and when (epoch millis), on this server; for
     * an edit a sync brought, who made it and when on the other one. Filled in by the server, never stored from what
     * an app sends, like [contactErasedAt].
     */
    val updatedBy: String? = null,
    val updatedAt: Long? = null,
    /**
     * H17 (R-43): someone asked and the patient has no known allergies, which is not the same as [allergies] never
     * recorded. Clinical (R-14, R-21): [withoutClinical] drops it. Never set together with [allergies]
     * ([PatientError.ALLERGIES_CONFLICT]); where two edits meet (sync), the recorded allergies win ([allergiesFirst]).
     */
    val noKnownAllergies: Boolean = false,
) {
    /** "Torres Pérez Ana María": the cédula's order. What lists show and search looks in. */
    val fullName: String
        get() = listOfNotNull(firstSurname, secondSurname, firstName, middleName).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * R-08 (AM 5216 art. 13): how the patient is named on screen and in documents. The [document] for a
     * [catastrophic] patient, otherwise the [fullName]. Every list, search, notice and PDF goes through this.
     */
    val displayLabel: String get() = if (catastrophic) document else fullName

    /** Age today, always derived from the birth date so it never goes stale. */
    val age: Int get() = ageOn(today())

    /** Completed years on [date]: one less if this year's birthday hasn't arrived yet. */
    fun ageOn(date: LocalDate): Int = completedYears(birthDate, date)

    /** R-06: whether the record lacks the legal representative it needs on [today] (see [needsRepresentative]). */
    fun missingRepresentative(today: LocalDate): Boolean =
        needsRepresentative(birthDate, legallyIncapable, today) &&
            listOf(representativeName, representativeDocument, representativeRelation, representativePhone).any { it.isNullOrBlank() }

    /**
     * R-21: without blood type, allergies (and [noKnownAllergies]), conditions and medications: what staff outside the
     * health chain gets. Keeps [catastrophic] (R-08).
     */
    fun withoutClinical(): PatientSummary =
        copy(bloodType = null, allergies = null, noKnownAllergies = false, conditions = null, medications = null)

    /**
     * H17: this patient with [noKnownAllergies] dropped if [allergies] are recorded too, as when a sync joins an edit
     * that recorded allergies with one that marked none: the recorded allergies are the safe side (R-43).
     */
    fun allergiesFirst(): PatientSummary =
        if (noKnownAllergies && !allergies.isNullOrBlank()) copy(noKnownAllergies = false) else this

    /**
     * How the patient travels in the patient list (F1 T5): [withoutClinical] (R-21), and a [catastrophic] one without
     * its names (R-08), so the list can't leak them whatever the app shows. [document] and [catastrophic] stay, so
     * [displayLabel] still works; the record itself (`GET /patients/{document}`) and sync's full list keep the names.
     */
    fun listed(): PatientSummary = withoutClinical().let {
        if (!catastrophic) it else it.copy(firstSurname = "", firstName = "", secondSurname = null, middleName = null)
    }

    /** R-32: without the [CONTACT_FIELDS], what an erasure request leaves. */
    fun withoutContact(): PatientSummary =
        copy(phone = null, email = null, address = null, emergencyName = null, emergencyRelation = null, emergencyPhone = null)

    /** Whether any clinical field (see [withoutClinical]) is filled in. */
    val hasClinical: Boolean get() = this != withoutClinical()

    /** For the avatar; "#" for a [catastrophic] patient, whose name isn't shown (R-08). */
    val initials: String
        get() = if (catastrophic) "#" else listOf(firstName, firstSurname).filter { it.isNotBlank() }.joinToString("") { it.trim().first().uppercase() }

    /**
     * Trimmed, single-spaced names; blank optional fields become null. What gets stored.
     * Once a first surname is filled in, the name counts as reviewed.
     */
    fun cleaned(): PatientSummary {
        fun String?.orNull() = this?.trim()?.ifEmpty { null }
        val surname = cleanName(firstSurname)
        return copy(
            firstSurname = surname, secondSurname = secondSurname?.let(::cleanName).orNull(),
            firstName = cleanName(firstName), middleName = middleName?.let(::cleanName).orNull(),
            nameNeedsReview = nameNeedsReview && surname.isEmpty(),
            document = document.trim(),
            phone = phone.orNull(), email = email.orNull(), address = address.orNull(),
            emergencyName = emergencyName.orNull(), emergencyRelation = emergencyRelation.orNull(),
            emergencyPhone = emergencyPhone.orNull(), bloodType = bloodType.orNull(),
            allergies = allergies.orNull(), conditions = conditions.orNull(), medications = medications.orNull(),
            representativeName = representativeName?.let(::cleanName).orNull(), representativeDocument = representativeDocument.orNull(),
            representativeRelation = representativeRelation.orNull(), representativePhone = representativePhone.orNull(),
        )
    }
}

/**
 * R-32 (LOPDP arts. 15 and 18): the JSON names of the patient's contact data, what a data erasure request removes.
 * Identification, the legal representative (R-06: who signs for a minor) and clinical data stay: the law requires
 * them. There is no marketing data to remove.
 */
val CONTACT_FIELDS = listOf("phone", "email", "address", "emergencyName", "emergencyRelation", "emergencyPhone")

/** Completed years from [birth] to [date]: one less if that year's birthday hasn't arrived yet. */
fun completedYears(birth: LocalDate, date: LocalDate): Int {
    val years = date.year - birth.year
    val birthdayPassed = date.month > birth.month || (date.month == birth.month && date.day >= birth.day)
    return if (birthdayPassed) years else years - 1
}

/**
 * The age a prescription prints (R-43, AM 0031‑2020 art. 6 ⚠️): under 5 completed years, in years and months
 * ("4 años 11 meses", months completed since the last birthday); from 5 on, in years ("34 años").
 */
fun ageText(birth: LocalDate, on: LocalDate): String {
    val years = completedYears(birth, on)
    if (years >= 5) return "$years años"
    val months = (on.year - birth.year) * 12 + (on.month.number - birth.month.number) - (if (on.day < birth.day) 1 else 0) - years * 12
    return "$years ${if (years == 1) "año" else "años"} $months ${if (months == 1) "mes" else "meses"}"
}

/** Age of majority in Ecuador. */
const val ADULT_AGE = 18

/** R-06: a minor on [today], or someone marked legally incapable, needs a legal representative. */
fun needsRepresentative(birthDate: LocalDate?, legallyIncapable: Boolean, today: LocalDate): Boolean =
    legallyIncapable || (birthDate != null && birthDate <= today && completedYears(birthDate, today) < ADULT_AGE)

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** "  ana   torres " -> "ana torres": trimmed, single spaces. */
fun cleanName(name: String): String = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

/**
 * R-06: the header a desktop sync sends (value "1") when it copies a patient that already exists on the other side.
 * Such a copy isn't a new patient: one from before R-06 may lack its legal representative and still syncs. A new
 * patient, sent without it, can't (C24). Any member that may register the patient may send it (F1 T6): it only
 * waives the required representative, and a representative's document, if given, is still checked.
 */
const val SYNC_COPY_HEADER = "X-Sync-Copy"

/** A10, R-11: who made the last edit a sync carries, on the server it was made on. Must be the caller. */
const val SYNC_EDITED_BY_HEADER = "X-Sync-Edited-By"

/** A10, R-11: when (epoch millis) that edit was made there. Not in the future, not before the stored history. */
const val SYNC_EDITED_AT_HEADER = "X-Sync-Edited-At"

/** R-22 (A02): the request is a desktop sync listing, logged as one SYNC_PULL per account, patient and day. */
const val SYNC_PULL_HEADER = "X-Sync-Pull"

enum class PatientError {
    FIRST_SURNAME_REQUIRED, FIRST_NAME_REQUIRED, NAME_TOO_LONG, DOCUMENT_REQUIRED, DOCUMENT_INVALID, DOCUMENT_TAKEN, BIRTH_DATE_REQUIRED, BIRTH_DATE_FUTURE,
    SEX_REQUIRED, EMAIL_INVALID, BLOOD_TYPE_INVALID, BRANCH_REQUIRED, REPRESENTATIVE_REQUIRED, REPRESENTATIVE_DOCUMENT_INVALID,
    /** A16 (R-02): a patient with a real document can't go back to a temporary code. */
    DOCUMENT_CHANGE_TO_TEMPORARY,
    /** H17: «Sin alergias conocidas» and recorded allergies at once; one of them is wrong. */
    ALLERGIES_CONFLICT,
}

/**
 * A16 (R-02): what correcting a patient's document from one of type [from] to one of type [to] can't be: once it has
 * a real document it never goes back to a temporary code ([DocumentType.SIN_DOCUMENTO]). The new document itself is
 * checked by [validate] like any other.
 */
fun documentChangeErrors(from: DocumentType?, to: DocumentType?): Set<PatientError> =
    if (from != DocumentType.SIN_DOCUMENTO && to == DocumentType.SIN_DOCUMENTO) setOf(PatientError.DOCUMENT_CHANGE_TO_TEMPORARY) else emptySet()

/**
 * Shared by the app (instant feedback, every problem at once) and the server (the real gate).
 * R-01: first surname and first name are required, each name part at most [MAX_NAME_PART] long. A patient whose
 * name still [needs review][PatientSummary.nameNeedsReview] only needs [firstName], so it stays editable and syncable.
 * R-02: a [DocumentType.CEDULA] must pass [isValidCedula], a [DocumentType.SIN_DOCUMENTO] [isTemporaryCode]. A null [documentType] (from before R-02) isn't checked,
 * for the same reason; the form always sends one.
 * R-06: when [needsRepresentative], the representative's four fields are required, also when editing in the app
 * (C24). [representativeRequired] false is only for records from before R-06, which stay valid until someone edits
 * them in the app: a sync copy ([SYNC_COPY_HEADER]) or a server update of a record that already lacked one.
 * A representative's document, when given, must match its [representativeDocumentType] (F3, R-02): a cédula (or
 * null, records from before F3) passes [isValidCedula]; a passport or refugee card is at most
 * [MAX_REPRESENTATIVE_DOCUMENT] characters; [DocumentType.SIN_DOCUMENTO] is refused, since whoever signs for someone
 * else must identify themselves. H17: [noKnownAllergies] can't come with [allergies] ([PatientError.ALLERGIES_CONFLICT]).
 */
fun validateNewPatient(
    firstSurname: String,
    secondSurname: String,
    firstName: String,
    middleName: String,
    document: String,
    birthDate: LocalDate?,
    sex: Sex?,
    email: String,
    existingDocuments: Set<String>,
    today: LocalDate,
    bloodType: String? = null,
    branchId: Long? = null,
    branchIds: Set<Long> = emptySet(),
    nameNeedsReview: Boolean = false,
    documentType: DocumentType? = null,
    legallyIncapable: Boolean = false,
    representativeName: String = "",
    representativeDocument: String = "",
    representativeRelation: String = "",
    representativePhone: String = "",
    representativeRequired: Boolean = true,
    representativeDocumentType: DocumentType? = null,
    allergies: String = "",
    noKnownAllergies: Boolean = false,
): Set<PatientError> = buildSet {
    if (cleanName(firstName).isEmpty()) add(PatientError.FIRST_NAME_REQUIRED)
    if (!nameNeedsReview) {
        if (cleanName(firstSurname).isEmpty()) add(PatientError.FIRST_SURNAME_REQUIRED)
        if (listOf(firstSurname, secondSurname, firstName, middleName).any { cleanName(it).length > MAX_NAME_PART }) {
            add(PatientError.NAME_TOO_LONG)
        }
    }
    when {
        document.isBlank() -> add(PatientError.DOCUMENT_REQUIRED)
        documentType == DocumentType.CEDULA && !isValidCedula(document.trim()) -> add(PatientError.DOCUMENT_INVALID)
        documentType == DocumentType.SIN_DOCUMENTO && !isTemporaryCode(document.trim()) -> add(PatientError.DOCUMENT_INVALID)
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
    if (representativeRequired && needsRepresentative(birthDate, legallyIncapable, today) &&
        listOf(representativeName, representativeDocument, representativeRelation, representativePhone).any { it.isBlank() }
    ) add(PatientError.REPRESENTATIVE_REQUIRED)
    val repDocument = representativeDocument.trim()
    val repDocumentValid = when (representativeDocumentType) {
        null, DocumentType.CEDULA -> isValidCedula(repDocument)
        DocumentType.PASAPORTE, DocumentType.REFUGIADO -> repDocument.length <= MAX_REPRESENTATIVE_DOCUMENT
        DocumentType.SIN_DOCUMENTO -> false
    }
    if ((repDocument.isNotEmpty() || representativeDocumentType == DocumentType.SIN_DOCUMENTO) && !repDocumentValid) {
        add(PatientError.REPRESENTATIVE_DOCUMENT_INVALID)
    }
    if (noKnownAllergies && allergies.isNotBlank()) add(PatientError.ALLERGIES_CONFLICT)
}

/** Longest passport or refugee card number of a legal representative (the column's size). */
const val MAX_REPRESENTATIVE_DOCUMENT = 32

fun PatientSummary.validate(
    existingDocuments: Set<String>,
    today: LocalDate,
    branchIds: Set<Long> = emptySet(),
    representativeRequired: Boolean = true,
): Set<PatientError> =
    validateNewPatient(
        firstSurname, secondSurname.orEmpty(), firstName, middleName.orEmpty(), document, birthDate, sex, email.orEmpty(),
        existingDocuments, today, bloodType, branchId, branchIds, nameNeedsReview, documentType,
        legallyIncapable, representativeName.orEmpty(), representativeDocument.orEmpty(), representativeRelation.orEmpty(),
        representativePhone.orEmpty(), representativeRequired, representativeDocumentType,
        allergies.orEmpty(), noKnownAllergies,
    )
