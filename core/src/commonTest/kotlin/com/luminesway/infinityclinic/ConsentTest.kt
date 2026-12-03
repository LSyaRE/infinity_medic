package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.Consent
import com.luminesway.infinityclinic.consultations.ConsentError.*
import com.luminesway.infinityclinic.consultations.ConsentProcedure
import com.luminesway.infinityclinic.consultations.ConsentStatus
import com.luminesway.infinityclinic.consultations.MAX_CONSENT_ATTACHMENT_BYTES
import com.luminesway.infinityclinic.consultations.ProcedureKind
import com.luminesway.infinityclinic.consultations.consentAttachmentErrors
import com.luminesway.infinityclinic.consultations.recordsConsents
import com.luminesway.infinityclinic.consultations.validate
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** R-15 (AM 5316): the shared checks of an informed consent. */
class ConsentTest {

    @Test
    fun psychologyRecordsConsentsAndNursingDoesNot() { // R-15
        assertEquals(
            setOf(StaffType.MEDICINA, StaffType.ODONTOLOGIA, StaffType.OBSTETRICIA, StaffType.PSICOLOGIA),
            StaffType.entries.filter { it.recordsConsents }.toSet(),
        )
    }
    private val procedure = ConsentProcedure(
        title = "Biopsia", kind = ProcedureKind.DIAGNOSTICO, description = "a", howPerformed = "b", duration = "c",
        benefits = "d", frequentRisks = "e", rareRisks = "f", alternatives = "g", aftercare = "h", consequences = "i",
    )
    private val accepted = Consent(1, ConsentStatus.ACEPTADO, procedure)

    @Test
    fun acceptedAndRefusedNeedTheProcedure() {
        assertEquals(emptySet(), accepted.validate(missingRepresentative = false))
        assertEquals(setOf(PROCEDURE_REQUIRED), accepted.copy(procedure = null).validate(false))
        assertEquals(setOf(PROCEDURE_REQUIRED), accepted.copy(procedure = procedure.copy(consequences = " ")).validate(false))
        assertEquals(setOf(FIELD_TOO_LONG), accepted.copy(procedure = procedure.copy(title = "x".repeat(201))).validate(false))
        // Only a revocation points at another consent.
        assertEquals(setOf(ORIGINAL_REQUIRED), accepted.copy(replacesId = 5).validate(false))
    }

    @Test
    fun revocationPointsAtTheConsent() {
        assertEquals(setOf(ORIGINAL_REQUIRED), Consent(1, ConsentStatus.REVOCADO).validate(false))
        assertEquals(emptySet(), Consent(1, ConsentStatus.REVOCADO, replacesId = 5).validate(false))
        // The original stays as it was; the state in force comes from the revocation pointing back.
        assertEquals(ConsentStatus.REVOCADO, accepted.copy(replacedById = 6).effectiveStatus)
        assertEquals(ConsentStatus.ACEPTADO, accepted.copy(replacedById = 6).status)
    }

    @Test
    fun aRefusalNobodySignsNeedsAWitness() {
        val refused = Consent(1, ConsentStatus.NEGADO, procedure, refusedToSign = true)
        assertEquals(setOf(WITNESS_REQUIRED), refused.validate(false))
        assertEquals(emptySet(), refused.copy(witnessName = "Pedro", witnessDocument = "0912345678").validate(false))
        // The witness only belongs to a refusal.
        val cleaned = accepted.copy(refusedToSign = true, witnessName = "Pedro").cleaned()
        assertEquals(false, cleaned.refusedToSign)
        assertEquals(null, cleaned.witnessName)
    }

    @Test
    fun aMinorWithoutRepresentativeCantConsent() {
        val today = LocalDate(2026, 12, 3)
        val minor = PatientSummary(firstSurname = "Torres", firstName = "Leo", document = "1700000002", birthDate = LocalDate(2015, 1, 1))
        assertTrue(minor.missingRepresentative(today))
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), accepted.validate(minor.missingRepresentative(today)))
        val represented = minor.copy(representativeName = "Luis", representativeDocument = "1710034065", representativeRelation = "Padre", representativePhone = "099")
        assertEquals(emptySet(), accepted.validate(represented.missingRepresentative(today)))
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), Consent(1, ConsentStatus.REVOCADO, replacesId = 5).validate(true))
    }

    @Test
    fun theScanIsAnImageOrPdfByItsBytes() {
        val pdf = "%PDF-1.7".encodeToByteArray()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)
        assertEquals(emptySet(), consentAttachmentErrors(pdf))
        assertEquals(emptySet(), consentAttachmentErrors(jpeg))
        assertEquals(setOf(ATTACHMENT_INVALID), consentAttachmentErrors("<html>".encodeToByteArray()))
        assertEquals(setOf(ATTACHMENT_INVALID), consentAttachmentErrors(null))
        assertEquals(setOf(ATTACHMENT_TOO_BIG), consentAttachmentErrors(pdf + ByteArray(MAX_CONSENT_ATTACHMENT_BYTES)))
    }
}
