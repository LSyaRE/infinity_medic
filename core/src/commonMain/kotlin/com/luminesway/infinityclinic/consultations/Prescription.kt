package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.numberToSpanishWords
import com.luminesway.infinityclinic.patients.DocumentType
import kotlinx.serialization.Serializable

/**
 * R-43: LOS arts. 7 g, 167 and 168 and Res. ACESS‑2022‑0046 (verified), plus the general prescription of the
 * AM 0031‑2020 art. 6 (quantity in numbers and words, allergies, CIE‑10, tear-off indications, antimicrobials valid
 * 3 days). ⚠️ That agreement was read in a reproduction, not the official PDF, and its 2022 reform wasn't reviewed: it
 * is applied as a prudent criterion (F3).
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
 *
 * R-43 (AM 0031‑2020 art. 6 ⚠️, F3): [quantityAmount] is how many units are dispensed, printed in numbers and words
 * ([quantityText]); [quantity] is then the unit or presentation ("cápsulas", "frasco de 120 ml"). Items stored before
 * F3 have no amount and keep the whole free text in [quantity]. [antimicrobial]: valid [ANTIMICROBIAL_VALID_DAYS] days
 * (art. 7).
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
    val quantityAmount: Int? = null,
    val antimicrobial: Boolean = false,
)

/** "21 (veintiuno) cápsulas" with a [PrescriptionItem.quantityAmount]; a record from before F3 prints its free text. */
fun PrescriptionItem.quantityText(): String =
    quantityAmount?.let { "$it (${numberToSpanishWords(it)}) $quantity" } ?: quantity

/** AM 0031‑2020 art. 7 ⚠️: an antimicrobial prescription is valid for 3 days. */
const val ANTIMICROBIAL_VALID_DAYS = 3

/** Longest [Prescription.warningSigns] and [Prescription.recommendations]. */
const val MAX_PRESCRIPTION_NOTE = 1000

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
 *
 * [warningSigns] and [recommendations]: the tear-off indications for the patient (R-43, AM 0031‑2020 art. 6 ⚠️),
 * optional, at most [MAX_PRESCRIPTION_NOTE] characters each.
 */
@Serializable
data class Prescription(
    val consultationId: Long,
    val items: List<PrescriptionItem> = emptyList(),
    val controlled: Boolean = false,
    val status: PrescriptionStatus = PrescriptionStatus.EMITIDA,
    val replacesId: Long? = null,
    val warningSigns: String? = null,
    val recommendations: String? = null,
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
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
) {
    /** Trimmed texts, a blank brand or note as null. */
    fun cleaned(): Prescription = copy(
        items = items.map {
            it.copy(
                genericName = it.genericName.trim(), brandName = it.brandName?.trim()?.ifEmpty { null },
                concentration = it.concentration.trim(), form = it.form.trim(), route = it.route.trim(),
                quantity = it.quantity.trim(), dose = it.dose.trim(), frequency = it.frequency.trim(),
            )
        },
        warningSigns = warningSigns?.trim()?.ifEmpty { null }, recommendations = recommendations?.trim()?.ifEmpty { null },
    )
}

enum class PrescriptionError { NO_ITEMS, ITEM_INCOMPLETE, DURATION_INVALID, CONTROLLED_ONE_ITEM, CONTROLLED_OVER_90_DAYS, CONTROLLED_NO_DOCUMENT, ORIGINAL_REQUIRED,
    QUANTITY_AMOUNT_INVALID, NOTE_TOO_LONG,
}

/** ACESS‑2022‑0046 art. 29: the longest treatment a controlled-substance prescription may cover. */
const val CONTROLLED_MAX_DAYS = 90

/**
 * Shared by the app (instant feedback) and the server (the real gate). An ANULADA record only needs the prescription
 * it voids; an EMITIDA one needs every field of every item, and a controlled one exactly one item for at most
 * [CONTROLLED_MAX_DAYS] days.
 *
 * R-43 (C09, decision 5): a controlled prescription is fine for a patient with a cédula, passport or refugee card, and
 * refused for one [DocumentType.SIN_DOCUMENTO] (R-02). It goes by the patient's [patientDocumentType], never by the
 * number, so a 17-digit passport is fine. Null (unknown, or a record from before R-02) skips it.
 *
 * R-43 (F3): each item of an EMITIDA one needs a [PrescriptionItem.quantityAmount] of 1 to 999 (what can be spelled
 * out), unless [allowLegacy]: a desktop sync of one issued before F3, which keeps its free-text quantity.
 */
fun Prescription.validate(patientDocumentType: DocumentType? = null, allowLegacy: Boolean = false): Set<PrescriptionError> = buildSet {
    if (status == PrescriptionStatus.ANULADA) {
        if (replacesId == null) add(PrescriptionError.ORIGINAL_REQUIRED)
        return@buildSet
    }
    if (items.isEmpty()) add(PrescriptionError.NO_ITEMS)
    val required = items.flatMap { listOf(it.genericName, it.concentration, it.form, it.route, it.quantity, it.dose, it.frequency) }
    if (required.any { it.isBlank() }) add(PrescriptionError.ITEM_INCOMPLETE)
    if (items.any { it.durationDays < 1 }) add(PrescriptionError.DURATION_INVALID)
    if (!allowLegacy && items.any { it.quantityAmount !in 1..999 }) add(PrescriptionError.QUANTITY_AMOUNT_INVALID)
    if (listOfNotNull(warningSigns, recommendations).any { it.length > MAX_PRESCRIPTION_NOTE }) add(PrescriptionError.NOTE_TOO_LONG)
    if (controlled) {
        if (items.size > 1) add(PrescriptionError.CONTROLLED_ONE_ITEM)
        if (items.any { it.durationDays > CONTROLLED_MAX_DAYS }) add(PrescriptionError.CONTROLLED_OVER_90_DAYS)
        if (patientDocumentType == DocumentType.SIN_DOCUMENTO) add(PrescriptionError.CONTROLLED_NO_DOCUMENT)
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
