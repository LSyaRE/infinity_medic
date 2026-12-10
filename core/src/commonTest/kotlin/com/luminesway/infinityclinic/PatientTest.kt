package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.PatientError.DOCUMENT_INVALID
import com.luminesway.infinityclinic.patients.PatientError.REPRESENTATIVE_DOCUMENT_INVALID
import com.luminesway.infinityclinic.patients.PatientError.REPRESENTATIVE_REQUIRED
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.validate
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PatientTest {
    /** A16 (R-02): a temporary code may become a real document, never the other way round. */
    @Test
    fun aDocumentNeverGoesBackToATemporaryCode() {
        val temporary = com.luminesway.infinityclinic.patients.PatientError.DOCUMENT_CHANGE_TO_TEMPORARY
        assertEquals(emptySet(), com.luminesway.infinityclinic.patients.documentChangeErrors(DocumentType.SIN_DOCUMENTO, DocumentType.CEDULA))
        assertEquals(setOf(temporary), com.luminesway.infinityclinic.patients.documentChangeErrors(DocumentType.CEDULA, DocumentType.SIN_DOCUMENTO))
        assertEquals(setOf(temporary), com.luminesway.infinityclinic.patients.documentChangeErrors(null, DocumentType.SIN_DOCUMENTO))
    }

    private val today = LocalDate(2026, 12, 2)
    private val adult = PatientSummary("Torres", "Ana", "AB1", LocalDate(1990, 1, 1), sex = Sex.FEMALE)
    private val minor = adult.copy(birthDate = LocalDate(2008, 12, 3)) // turns 18 tomorrow
    private val representative = minor.copy(
        representativeName = "Luis Torres", representativeDocument = "1710034065",
        representativeRelation = "Padre", representativePhone = "0991234567",
    )

    private fun PatientSummary.errors(required: Boolean = true) = validate(emptySet(), today, representativeRequired = required)

    @Test
    fun minorsAndIncapablePatientsNeedARepresentative() {
        // R-06: an adult needs none; a minor (or an adult marked incapable) needs all four fields.
        assertEquals(emptySet(), adult.errors())
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), minor.errors())
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), adult.copy(legallyIncapable = true).errors())
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), representative.copy(representativePhone = " ").errors())
        assertEquals(emptySet(), representative.errors())
        assertEquals(emptySet(), minor.copy(birthDate = LocalDate(2008, 12, 2)).errors()) // 18 today
        assertTrue(minor.missingRepresentative(today))
        assertFalse(representative.missingRepresentative(today))
    }

    @Test
    fun aPatientWithoutDocumentHasATemporary17DigitCode() {
        // R-02: exactly 17 digits for SIN_DOCUMENTO; the same number is a valid passport too.
        val none = adult.copy(document = " 12345678901234567 ", documentType = DocumentType.SIN_DOCUMENTO)
        assertEquals(emptySet(), none.errors())
        for (bad in listOf("1234567890123456", "123456789012345678", "1234567890123456X", "AB1")) {
            assertEquals(setOf(DOCUMENT_INVALID), none.copy(document = bad).errors(), bad)
        }
        assertEquals(emptySet(), none.copy(documentType = DocumentType.PASAPORTE).errors())
    }

    @Test
    fun theRepresentativesCedulaIsCheckedAndOldRecordsStayEditable() {
        assertEquals(setOf(REPRESENTATIVE_DOCUMENT_INVALID), representative.copy(representativeDocument = "1710034066").errors())
        assertEquals(emptySet(), minor.errors(required = false))
        assertEquals(setOf(REPRESENTATIVE_DOCUMENT_INVALID), minor.copy(representativeDocument = "123").errors(required = false))
    }

    @Test
    fun aCatastrophicPatientIsShownByDocumentEvenToReception() {
        // R-08: the document replaces the name, avatar included; withoutClinical (R-21) keeps the mark.
        assertEquals("Torres Ana", adult.displayLabel)
        val marked = adult.copy(catastrophic = true, allergies = "Penicilina")
        assertEquals("AB1", marked.displayLabel)
        assertEquals("#", marked.initials)
        assertEquals("AB1", marked.withoutClinical().displayLabel)
        assertFalse(marked.withoutClinical().hasClinical)
    }
}
