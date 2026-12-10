package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.ageText
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** R-43 (AM 0031-2020 art. 6): under 5, the prescription states the age in years and months. */
class PatientAgeTest {
    @Test
    fun ageTextShowsMonthsOnlyUnderFive() {
        val today = LocalDate(2026, 12, 9)
        assertEquals("5 años", ageText(LocalDate(2021, 12, 9), today))
        assertEquals("4 años 11 meses", ageText(LocalDate(2022, 1, 9), today))
        assertEquals("4 años 10 meses", ageText(LocalDate(2022, 1, 10), today)) // the 11th month completes tomorrow
        assertEquals("0 años 7 meses", ageText(LocalDate(2026, 5, 1), today))
        assertEquals("1 año 1 mes", ageText(LocalDate(2025, 11, 9), today))
        assertEquals("34 años", ageText(LocalDate(1992, 6, 1), today))
    }
}
