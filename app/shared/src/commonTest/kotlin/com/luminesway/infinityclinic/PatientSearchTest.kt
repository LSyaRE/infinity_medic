package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.matches
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PatientSearchTest {
    private val lucia = PatientSummary(
        "Paredes", "Lucía", "0912345603", LocalDate(2018, 12, 20), secondSurname = "Gómez", middleName = "Inés",
    )

    @Test
    fun matchesAnyNamePartIgnoringAccentsAndCase() {
        assertTrue(lucia.matches("lucia"))
        assertTrue(lucia.matches("GOMEZ"))
        assertTrue(lucia.matches("  paredes "))
        assertTrue(lucia.matches("ines"))
        assertTrue(lucia.matches("lucia  paredes")) // words in any order
        assertFalse(lucia.matches("lucia torres"))
        assertTrue(lucia.matches("345603"))
        assertTrue(lucia.matches(""))
        assertFalse(lucia.matches("carlos"))
    }

    @Test
    fun aCatastrophicPatientIsFoundByDocumentOnly() {
        // R-08: typing the name must not tie it to the patient whose list entry shows only the document.
        val marked = lucia.copy(catastrophic = true)
        assertFalse(marked.matches("lucia"))
        assertTrue(marked.matches("0912345603"))
    }

    @Test
    fun ageCountsOnlyCompletedYears() {
        assertEquals(7, lucia.ageOn(LocalDate(2026, 12, 19))) // day before the birthday
        assertEquals(8, lucia.ageOn(LocalDate(2026, 12, 20))) // on the birthday
        assertEquals(7, lucia.ageOn(LocalDate(2026, 6, 1)))   // earlier month
        val leap = PatientSummary("Paz", "Ana", "1", LocalDate(2000, 2, 29))
        assertEquals(24, leap.ageOn(LocalDate(2025, 2, 28)))  // leap-day birthday counts from Mar 1
        assertEquals(25, leap.ageOn(LocalDate(2025, 3, 1)))
    }
}
