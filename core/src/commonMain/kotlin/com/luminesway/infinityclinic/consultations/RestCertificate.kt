package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.clinics.MAX_CONTACT
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.Typology
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/**
 * R-44: a rest certificate (certificado médico de reposo) the IESS accepts, issued from one [Consultation]
 * ([consultationId]) with one of its CIE‑10 [diagnosis]. Rest goes [from] and [to] whole days, both included, never
 * hours ([days]). [hospitalizedFrom]/[hospitalizedTo] are the admission and discharge when there was one, and
 * [deliveredOn] the birth for maternity (point 8 of the IESS instructions). [symptomatic], [employer] and [jobTitle]
 * are the extra data the gob.ec page asks for; null when not said.
 *
 * R-12: never edited nor deleted. To annul one, issue a new one whose [replacesId] points at it; the server fills in
 * the original's [replacedById] and its PDF then says it was annulled.
 * R-11: [authorEmail] and [createdAt] are set by the server, whatever is sent; [authorName] is the profile's name when it was issued.
 */
@Serializable
data class RestCertificate(
    val consultationId: Long,
    val from: LocalDate,
    val to: LocalDate,
    val diagnosis: Diagnosis,
    val hospitalizedFrom: LocalDate? = null,
    val hospitalizedTo: LocalDate? = null,
    val deliveredOn: LocalDate? = null,
    val symptomatic: Boolean? = null,
    val employer: String? = null,
    val jobTitle: String? = null,
    val replacesId: Long? = null,
    // Filled in by the server:
    val id: Long = 0,
    val clinicId: Long = 0,
    val document: String = "",
    val authorEmail: String = "",
    val authorName: String? = null,
    val createdAt: Long = 0,
    val replacedById: Long? = null,
    /** R-11, R-42: the issuer as when issued; filled when listed. */
    val issuer: Issuer? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
) {
    /** Days of rest, both ends included: always `to - from + 1`, so it can never disagree with the dates. */
    val days: Int get() = from.daysUntil(to) + 1

    /** Trimmed texts, blanks as null. */
    fun cleaned(): RestCertificate =
        copy(employer = employer?.trim()?.ifEmpty { null }, jobTitle = jobTitle?.trim()?.ifEmpty { null })
}

enum class RestCertificateError {
    NOT_ALLOWED, DATES_INVALID, TOO_MANY_DAYS, DIAGNOSIS_NOT_IN_CONSULTATION, NOT_ORAL_HEALTH, HOSPITALIZATION_INVALID,
    FIELD_TOO_LONG,
    /** [RestCertificate.from] is before the patient was seen, or after both the day it is issued and the day after the visit. */
    START_OUT_OF_RANGE,
}

/**
 * R-44 (IESS instructions 10.1): the most days one certificate may give, or null if [staffType] can't issue one
 * (only physicians, dentists and obstetricians do). [typology] is the branch where the patient was seen (R-50) and
 * [specialty] the professional's, from their profile: any specialty counts as a specialist, so general practitioners
 * leave it blank. Unknown typology means the lowest limit.
 *
 * - Obstetrician (pregnancy control), general practitioner, rural, emergency: 3.
 * - Specialist in outpatient care of the 2nd or 3rd level: 7.
 * - [hospitalized] in a day hospital (surgery): 15. In a hospital: 30. Both renewable with a new certificate.
 *
 * F3 (decision D-F3-1, option A): the specialty stays self-declared; the certificate's PDF prints it as «declarada por
 * el profesional».
 */
// ponytail: specialty is self-declared; add an admin-confirmed flag on Members if the IESS rejects certificates.
fun maxRestDays(staffType: StaffType, specialty: String?, typology: Typology?, hospitalized: Boolean = false): Int? = when {
    !staffType.prescribes -> null // the same professions that prescribe (LOS art. 168)
    staffType == StaffType.OBSTETRICIA -> 3
    hospitalized && typology in HOSPITALS -> 30
    hospitalized && typology == Typology.DAY_HOSPITAL -> 15
    !specialty.isNullOrBlank() && typology != null && !typology.code.startsWith("1-") -> 7
    else -> 3
}

private val HOSPITALS = setOf(Typology.BASIC_HOSPITAL, Typology.GENERAL_HOSPITAL, Typology.SPECIALIZED_HOSPITAL, Typology.SPECIALTIES_HOSPITAL)

/**
 * Dentists give rest only for oral health (R-44): CIE‑10 K00–K14, diseases of the oral cavity, salivary glands and jaws.
 */
// ponytail: K00–K14 only; add injury codes (S02.5 broken tooth…) if dentists need them.
fun isOralHealth(code: String): Boolean = code.length >= 3 && code[0] == 'K' && code.substring(1, 3).toIntOrNull()?.let { it <= 14 } == true

/**
 * Shared by the app (instant feedback) and the server (the real gate). [consultationDiagnoses] are those of the
 * consultation it hangs from; the certificate's diagnosis must be one of them. See [maxRestDays] for the rest, counted
 * from [RestCertificate.from].
 *
 * R-44: rest starts between [attendedOn] (the day of that consultation) and [issuedOn] (the day it is issued), both
 * included, or on the day after [attendedOn] even if that is after [issuedOn]: a patient seen at night rests from the
 * next morning (decided in C09, question 9). The IESS instructions (recetas-y-certificados §2) only ask for the dates
 * "desde y hasta"; they don't say how far back rest may start, so a physician certifies only days from when they saw
 * the patient, never before nor further ahead.
 * Hospitalization dates can't be after [issuedOn] either: the admission and discharge are facts already known.
 * Both days must be taken in the same zone: the app uses the device's, the server accepts either of Ecuador's
 * (mainland or Galápagos), so the two agree near midnight.
 */
fun RestCertificate.validate(
    staffType: StaffType,
    specialty: String?,
    typology: Typology?,
    consultationDiagnoses: List<Diagnosis>,
    attendedOn: LocalDate,
    issuedOn: LocalDate,
): Set<RestCertificateError> = buildSet {
    val max = maxRestDays(staffType, specialty, typology, hospitalized = hospitalizedFrom != null)
    if (max == null) add(RestCertificateError.NOT_ALLOWED)
    if (to < from) add(RestCertificateError.DATES_INVALID) else if (max != null && days > max) add(RestCertificateError.TOO_MANY_DAYS)
    if (consultationDiagnoses.none { it.code == diagnosis.code && it.system == diagnosis.system && it.version == diagnosis.version }) {
        add(RestCertificateError.DIAGNOSIS_NOT_IN_CONSULTATION)
    }
    if (staffType == StaffType.ODONTOLOGIA && !isOralHealth(diagnosis.code)) add(RestCertificateError.NOT_ORAL_HEALTH)
    val admitted = hospitalizedFrom
    val discharged = hospitalizedTo
    val hospitalizationOk = if (admitted == null || discharged == null) {
        admitted == discharged && deliveredOn == null // both or neither; a birth needs the stay around it
    } else discharged >= admitted && (deliveredOn == null || deliveredOn in admitted..discharged)
    val hospitalizationPast = listOfNotNull(admitted, discharged, deliveredOn).all { it <= issuedOn }
    if (!hospitalizationOk || !hospitalizationPast) add(RestCertificateError.HOSPITALIZATION_INVALID)
    if (from !in attendedOn..maxOf(issuedOn, attendedOn.plus(1, DateTimeUnit.DAY))) add(RestCertificateError.START_OUT_OF_RANGE)
    if (listOfNotNull(employer, jobTitle).any { it.trim().length > MAX_CONTACT }) add(RestCertificateError.FIELD_TOO_LONG)
}
