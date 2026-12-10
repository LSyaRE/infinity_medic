package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientError
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.validate
import kotlinx.datetime.LocalDate
import kotlin.test.*

/** H17 (R-21, R-43): «Sin alergias conocidas» is clinical, and never stands next to recorded allergies. */
class NoKnownAllergiesTest {
    private val today = LocalDate(2026, 12, 9)
    private val ana = PatientSummary("Torres", "Ana", "1700000001", LocalDate(1990, 1, 1), sex = Sex.FEMALE)

    @Test
    fun cantBeSetWithAllergies() {
        assertTrue(PatientError.ALLERGIES_CONFLICT in ana.copy(noKnownAllergies = true, allergies = "Penicilina").validate(emptySet(), today))
        assertEquals(emptySet(), ana.copy(noKnownAllergies = true).validate(emptySet(), today))
        assertEquals(emptySet(), ana.copy(noKnownAllergies = true, allergies = "  ").validate(emptySet(), today))
    }

    @Test
    fun withoutClinicalDropsIt() {
        val marked = ana.copy(noKnownAllergies = true)
        assertFalse(marked.withoutClinical().noKnownAllergies)
        assertFalse(marked.listed().noKnownAllergies)
        assertTrue(marked.hasClinical) // reception sending it is refused, like allergies
    }

    @Test
    fun recordedAllergiesWin() {
        assertEquals(ana.copy(allergies = "Látex"), ana.copy(allergies = "Látex", noKnownAllergies = true).allergiesFirst())
        val none = ana.copy(noKnownAllergies = true)
        assertEquals(none, none.allergiesFirst())
    }
}
