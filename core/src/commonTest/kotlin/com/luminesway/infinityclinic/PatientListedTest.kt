package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSummary
import kotlinx.datetime.LocalDate
import kotlin.test.*

/** R-08, R-21: the list view of a patient carries no clinical data, and no name for a catastrophic one. */
class PatientListedTest {
    @Test
    fun listedHidesClinicalAndCatastrophicNames() {
        val p = PatientSummary(
            firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1),
            allergies = "Penicilina", catastrophic = true, secondSurname = "Paz", middleName = "Andrés",
        )
        val l = p.listed()
        assertEquals("", l.firstSurname); assertEquals("", l.firstName); assertNull(l.secondSurname); assertNull(l.middleName)
        assertNull(l.allergies); assertTrue(l.catastrophic); assertEquals("1700000001", l.displayLabel)
    }

    @Test
    fun listedKeepsOrdinaryNames() {
        val p = PatientSummary(firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1), allergies = "Penicilina")
        assertEquals("Torres Luis", p.listed().fullName)
        assertNull(p.listed().allergies)
    }
}
