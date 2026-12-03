package com.luminesway.infinityclinic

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
