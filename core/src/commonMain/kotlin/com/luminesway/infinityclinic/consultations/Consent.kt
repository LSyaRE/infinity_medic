package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.clinics.MAX_CONTACT
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.ScanProblem
import com.luminesway.infinityclinic.scannedFileProblem
import com.luminesway.infinityclinic.patients.DocumentType
import kotlinx.serialization.Serializable

/**
 * R-15 (AM 5316): the three states of an informed consent (form 024). [ACEPTADO] and [NEGADO] answer a procedure
 * (sections g and h); [REVOCADO] withdraws an accepted one later (section i).
 */
enum class ConsentStatus { ACEPTADO, NEGADO, REVOCADO }

/** Form 024 b: whether the procedure is diagnostic or therapeutic. */
enum class ProcedureKind { DIAGNOSTICO, TERAPEUTICO }

/** Form 024 a: type of care. */
enum class CareSetting { AMBULATORIA, INTERNACION }

/**
 * Sections a–f of form 024 (AM 5316): what the patient is told before deciding. The establishment, date and time and
 * the patient's name and record number of section a come from the record itself. The drawing of b goes on paper (or
 * in the scanned attachment); it isn't stored here. [service] and [patientRisks] may be blank.
 */
@Serializable
data class ConsentProcedure(
    val title: String,
    val kind: ProcedureKind,
    val setting: CareSetting = CareSetting.AMBULATORIA,
    val service: String = "",
    val description: String,
    val howPerformed: String,
    val duration: String,
    val benefits: String,
    val frequentRisks: String,
    val rareRisks: String,
    val patientRisks: String = "",
    val alternatives: String,
    val aftercare: String,
    val consequences: String,
) {
    /** Every text trimmed. */
    fun cleaned() = copy(
        title = title.trim(), service = service.trim(), description = description.trim(), howPerformed = howPerformed.trim(),
        duration = duration.trim(), benefits = benefits.trim(), frequentRisks = frequentRisks.trim(), rareRisks = rareRisks.trim(),
        patientRisks = patientRisks.trim(), alternatives = alternatives.trim(), aftercare = aftercare.trim(), consequences = consequences.trim(),
    )

    internal val required get() =
        listOf(title, description, howPerformed, duration, benefits, frequentRisks, rareRisks, alternatives, aftercare, consequences)
}

/**
 * R-15: one record of an informed consent (form 024), taken during the consultation [consultationId].
 *
 * An [ConsentStatus.ACEPTADO] or [ConsentStatus.NEGADO] one carries the [procedure] (sections a–f). A
 * [ConsentStatus.REVOCADO] one carries none: its [replacesId] points at the accepted consent it withdraws.
 * R-12: never edited nor deleted; revoking adds a record and the server fills the original's [replacedById], so
 * [effectiveStatus] reads REVOCADO while the original stays as it was.
 *
 * Who signs (AM 5316, §2): the patient, or for a minor or someone legally incapable their legal representative (R-06).
 * The server copies the representative from the patient's record when the consent is taken ([representativeName]…),
 * so it reads the same after the record changes; a desktop sync carries that copy to the other server, which keeps it. In a refusal the patient may refuse to sign ([refusedToSign]): then a
 * witness from outside the establishment signs ([witnessName], [witnessDocument]).
 * R-11: [authorEmail], [authorName] (the professional, as their profile said then) and [createdAt] are the server's.
 * The fingerprint of a signer who can't write is biometric data (LOPDP art. 4): it stays on the scanned paper
 * ([hasAttachment]), never digitized.
 */
@Serializable
data class Consent(
    val consultationId: Long,
    val status: ConsentStatus,
    val procedure: ConsentProcedure? = null,
    val refusedToSign: Boolean = false,
    val witnessName: String? = null,
    val witnessDocument: String? = null,
    val replacesId: Long? = null,
    // Filled in by the server:
    val id: Long = 0,
    val clinicId: Long = 0,
    val document: String = "",
    val authorEmail: String = "",
    val authorName: String? = null,
    val createdAt: Long = 0,
    val representativeName: String? = null,
    val representativeDocument: String? = null,
    val representativeRelation: String? = null,
    val representativePhone: String? = null,
    /** R-06, R-02 (F3): the kind of ID [representativeDocument] is; null means a cédula. */
    val representativeDocumentType: DocumentType? = null,
    val replacedById: Long? = null,
    val hasAttachment: Boolean = false,
    /** R-11, R-42: the professional as when recorded; filled when listed. */
    val issuer: Issuer? = null,
    /** R-11: who added the scan and when (server clock), along with [hasAttachment]. */
    val attachedBy: String? = null,
    val attachedAt: Long? = null,
    /** A08: identity across servers (R-03, R-12): made by the creating app, or by the server if missing; never changed once stored. */
    val uid: String? = null,
) {
    /** The state in force: REVOCADO once a revocation points at it, else its own [status]. */
    val effectiveStatus: ConsentStatus get() = if (replacedById != null) ConsentStatus.REVOCADO else status

    /** Trimmed, blanks as null; the witness only stays on a refusal the patient didn't sign. */
    fun cleaned(): Consent {
        val witnessed = status == ConsentStatus.NEGADO && refusedToSign
        return copy(
            procedure = procedure?.cleaned(),
            refusedToSign = witnessed,
            witnessName = witnessName?.trim()?.ifEmpty { null }?.takeIf { witnessed },
            witnessDocument = witnessDocument?.trim()?.ifEmpty { null }?.takeIf { witnessed },
        )
    }
}

enum class ConsentError {
    PROCEDURE_REQUIRED, FIELD_TOO_LONG, WITNESS_REQUIRED, ORIGINAL_REQUIRED, REPRESENTATIVE_REQUIRED,
    ATTACHMENT_INVALID, ATTACHMENT_TOO_BIG,
}

/** Longest procedure title accepted. */
const val MAX_CONSENT_TITLE = 200

/**
 * Shared by the app (instant feedback) and the server (the real gate). An accepted or refused consent needs every
 * required field of [Consent.procedure] and no [Consent.replacesId]; a revocation needs the consent it revokes. A
 * refusal the patient didn't sign needs the witness. [missingRepresentative] is
 * [com.luminesway.infinityclinic.patients.PatientSummary.missingRepresentative] today: a minor or legally incapable
 * patient without a representative on record can't consent nor revoke (AM 5316, R-06).
 */
fun Consent.validate(missingRepresentative: Boolean): Set<ConsentError> = buildSet {
    if (status == ConsentStatus.REVOCADO) {
        if (replacesId == null) add(ConsentError.ORIGINAL_REQUIRED)
    } else {
        if (replacesId != null) add(ConsentError.ORIGINAL_REQUIRED)
        val p = procedure
        if (p == null || p.required.any { it.isBlank() }) add(ConsentError.PROCEDURE_REQUIRED)
        if (p != null && (p.title.trim().length > MAX_CONSENT_TITLE || p.service.trim().length > MAX_CONTACT)) add(ConsentError.FIELD_TOO_LONG)
    }
    if (status == ConsentStatus.NEGADO && refusedToSign && (witnessName.isNullOrBlank() || witnessDocument.isNullOrBlank())) {
        add(ConsentError.WITNESS_REQUIRED)
    }
    if (listOfNotNull(witnessName, witnessDocument).any { it.trim().length > MAX_CONTACT }) add(ConsentError.FIELD_TOO_LONG)
    if (missingRepresentative) add(ConsentError.REPRESENTATIVE_REQUIRED)
}

/** Biggest scanned consent accepted: a few signed pages. */
const val MAX_CONSENT_ATTACHMENT_BYTES = 5_000_000

/** A PDF by its magic bytes (`%PDF-`). */
fun isPdf(bytes: ByteArray): Boolean = "%PDF-".encodeToByteArray().let { m -> bytes.size >= m.size && m.indices.all { bytes[it] == m[it] } }

/** R-15: the signed paper, scanned. PNG, JPEG or PDF by their magic bytes (never by the name) and at most [MAX_CONSENT_ATTACHMENT_BYTES]. */
fun consentAttachmentErrors(bytes: ByteArray?): Set<ConsentError> = when (scannedFileProblem(bytes, MAX_CONSENT_ATTACHMENT_BYTES)) {
    ScanProblem.INVALID -> setOf(ConsentError.ATTACHMENT_INVALID)
    ScanProblem.TOO_BIG -> setOf(ConsentError.ATTACHMENT_TOO_BIG)
    null -> emptySet()
}

/**
 * R-15: the scan of consent [consentId] with its signatures, [data] in Base64. Added once, never replaced (R-12);
 * [uploadedBy] and [uploadedAt] are the server's (R-11). Only [data] is sent.
 */
@Serializable
data class ConsentAttachment(
    val data: String,
    val consentId: Long = 0,
    val uploadedBy: String = "",
    val uploadedAt: Long = 0,
)

// Form 024's fixed texts (AM 5316, sections g, h and i), copied word for word: never reword them.

/** Section g, «Declaratoria de consentimiento informado». */
const val CONSENT_DECLARATION_TEXT =
    "He facilitado la información completa que conozco, y me ha sido solicitada, sobre los antecedentes personales, " +
        "familiares y de mi estado de salud. Soy consciente de que omitir estos datos puede afectar los resultados del " +
        "tratamiento. Estoy de acuerdo con el procedimiento que se me ha propuesto; he sido informado de las ventajas e " +
        "inconvenientes del mismo; se me ha explicado de forma clara en qué consiste, los beneficios y posibles riesgos del " +
        "procedimiento. He escuchado, leído y comprendido la información recibida y se me ha dado la oportunidad de preguntar " +
        "sobre el procedimiento. He tomado consciente y libremente la decisión de autorizar el procedimiento. Consiento que " +
        "durante la intervención, me realicen otro procedimiento adicional, si es considerado necesario según el juicio del " +
        "profesional de la salud, para mi beneficio. También conozco que puedo retirar mi consentimiento cuando lo estime oportuno"

/** Section h, «Negativa del consentimiento informado». */
const val CONSENT_REFUSAL_TEXT =
    "Una vez que he entendido claramente el procedimiento propuesto, así como las consecuencias posibles si no se realiza " +
        "la intervención, no autorizo y me niego a que se me realice el procedimiento propuesto y libero de responsabilidades " +
        "futuras de cualquier índole al establecimiento de salud y al profesional sanitario que me atiende, por no realizar la " +
        "intervención sugerida"

/** Section i, «Revocatoria del consentimiento informado». */
const val CONSENT_REVOCATION_TEXT =
    "De forma libre y voluntaria, revoco el consentimiento realizado en fecha y manifiesto expresamente mi deseo de no " +
        "continuar con el procedimiento médico que doy por finalizado en esta fecha: __________. Libero de responsabilidades " +
        "futuras de cualquier índole al establecimiento de salud y al profesional sanitario que me atiende"

/**
 * R-15: who records or revokes informed consents: the professionals who [prescribe][prescribes] plus psychology,
 * which also obtains consent for its interventions. Nursing doesn't (C21). The server enforces it (R-21).
 */
val StaffType.recordsConsents: Boolean
    get() = prescribes || this == StaffType.PSICOLOGIA
