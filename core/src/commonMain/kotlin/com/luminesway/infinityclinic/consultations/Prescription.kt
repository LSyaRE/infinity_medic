package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.clinics.StaffType
import kotlinx.serialization.Serializable

/**
 * R-43, only its verified parts (LOS arts. 7 g, 167 and 168; Res. ACESS‑2022‑0046). The layout of the AM 0031‑2020
 * (blocks, tear-off instructions, quantities in words) comes from an unverified source and is left out.
 */
enum class PrescriptionStatus {
    /** A prescription in force, new or replacing another ([Prescription.replacesId]). */
    EMITIDA,

    /** A record that voids the prescription [Prescription.replacesId] points at; it carries no items. */
    ANULADA,
}

/**
 * One medicine of a [Prescription]. LOS art. 7 g: the generic name (DCI) is required and always printed first; the
 * brand is optional. [durationDays] is a number so the 90-day cap of controlled substances can be checked.
 */
@Serializable
data class PrescriptionItem(
    val genericName: String,
    val brandName: String? = null,
    val concentration: String,
    val form: String,
    val route: String,
    val quantity: String,
    val dose: String,
    val frequency: String,
    val durationDays: Int,
)

/**
 * A prescription written during the consultation [consultationId]. Typed, never handwritten (LOS art. 167).
 *
 * R-12: never edited nor deleted. Voiding it is a new record with [status] ANULADA, and reissuing a new EMITIDA one;
 * both point at it with [replacesId], and the server fills its [replacedById]. R-11: [authorEmail] and [issuedAt] are
 * the server's (the signed-in account and its clock).
 *
 * [controlled]: a psychotropic or narcotic (ACESS‑2022‑0046). Only the prescription is recorded here, with the
 * patient's document, record number and the consultation's CIE‑10 diagnosis; the official ACESS form (its number and
 * QR are ACESS's) is not generated. R-46: never sent to the patient by e-mail or notification.
 */
@Serializable
data class Prescription(
    val consultationId: Long,
    val items: List<PrescriptionItem> = emptyList(),
    val controlled: Boolean = false,
    val status: PrescriptionStatus = PrescriptionStatus.EMITIDA,
    val replacesId: Long? = null,
    // Filled in by the server:
    val id: Long = 0,
    val clinicId: Long = 0,
    val document: String = "",
    val authorEmail: String = "",
    val authorName: String? = null,
    val issuedAt: Long = 0,
    val replacedById: Long? = null,
    /** R-11, R-42: the prescriber as when issued; filled when listed. */
    val issuer: Issuer? = null,
) {
    /** Trimmed texts, a blank brand as null. */
    fun cleaned(): Prescription = copy(
        items = items.map {
            it.copy(
                genericName = it.genericName.trim(), brandName = it.brandName?.trim()?.ifEmpty { null },
                concentration = it.concentration.trim(), form = it.form.trim(), route = it.route.trim(),
                quantity = it.quantity.trim(), dose = it.dose.trim(), frequency = it.frequency.trim(),
            )
        },
    )
}

enum class PrescriptionError { NO_ITEMS, ITEM_INCOMPLETE, DURATION_INVALID, CONTROLLED_ONE_ITEM, CONTROLLED_OVER_90_DAYS, CONTROLLED_NO_DOCUMENT, ORIGINAL_REQUIRED }

/** ACESS‑2022‑0046 art. 29: the longest treatment a controlled-substance prescription may cover. */
const val CONTROLLED_MAX_DAYS = 90

/**
 * R-02: the temporary 17-digit code of a patient without an ID document (AM 115 art. 10). There is no "no document"
 * [com.luminesway.infinityclinic.patients.DocumentType] yet, so such a patient is told apart by the code itself.
 */
// ponytail: a real passport or refugee number of exactly 17 digits would count as no document; check the type once R-02 adds one for it.
fun isTemporaryCode(document: String): Boolean = document.trim().let { it.length == 17 && it.all(Char::isDigit) }

/**
 * Shared by the app (instant feedback) and the server (the real gate). An ANULADA record only needs the prescription
 * it voids; an EMITIDA one needs every field of every item, and a controlled one exactly one item for at most
 * [CONTROLLED_MAX_DAYS] days.
 *
 * R-43 (C09, decision 5): a controlled prescription is fine for a patient with a cédula, passport or refugee card, and
 * refused for one without a document, whose [patientDocument] is a [temporary code][isTemporaryCode]. Null skips it.
 */
fun Prescription.validate(patientDocument: String? = null): Set<PrescriptionError> = buildSet {
    if (status == PrescriptionStatus.ANULADA) {
        if (replacesId == null) add(PrescriptionError.ORIGINAL_REQUIRED)
        return@buildSet
    }
    if (items.isEmpty()) add(PrescriptionError.NO_ITEMS)
    val required = items.flatMap { listOf(it.genericName, it.concentration, it.form, it.route, it.quantity, it.dose, it.frequency) }
    if (required.any { it.isBlank() }) add(PrescriptionError.ITEM_INCOMPLETE)
    if (items.any { it.durationDays < 1 }) add(PrescriptionError.DURATION_INVALID)
    if (controlled) {
        if (items.size > 1) add(PrescriptionError.CONTROLLED_ONE_ITEM)
        if (items.any { it.durationDays > CONTROLLED_MAX_DAYS }) add(PrescriptionError.CONTROLLED_OVER_90_DAYS)
        if (patientDocument != null && isTemporaryCode(patientDocument)) add(PrescriptionError.CONTROLLED_NO_DOCUMENT)
    }
}

/**
 * R-43 (C09, decision 4): whether the account [email] may void or reissue this prescription: its author, or an
 * administrator of the clinic ([isClinicAdmin], [com.luminesway.infinityclinic.clinics.Role.ADMIN]). The server
 * enforces it; the app only offers the actions to them.
 */
fun Prescription.mayBeReplacedBy(email: String, isClinicAdmin: Boolean): Boolean =
    isClinicAdmin || authorEmail.equals(email, ignoreCase = true)

/** LOS art. 168: only medicine, dentistry and obstetrics prescribe. The server enforces it (R-21). */
val StaffType.prescribes: Boolean
    get() = this == StaffType.MEDICINA || this == StaffType.ODONTOLOGIA || this == StaffType.OBSTETRICIA
