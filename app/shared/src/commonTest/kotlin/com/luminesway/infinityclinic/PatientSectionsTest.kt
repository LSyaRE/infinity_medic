package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSection
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.reselect
import kotlinx.datetime.LocalDate
import com.luminesway.infinityclinic.patients.visibleSections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PatientSectionsTest {
    @Test fun visibleSectionsHidesClinicalForReception() {
        assertEquals(listOf(PatientSection.PERSONAL, PatientSection.APPOINTMENTS), visibleSections(showClinical = false))
    }

    @Test fun healthStaffSeesEverySection() {
        assertEquals(PatientSection.entries, visibleSections(showClinical = true))
    }

    // P1, R-43: clicking the open patient's row again must not swap the loaded record for the row without allergies.
    @Test fun reselectingTheOpenPatientKeepsTheLoadedRecord() {
        val record = PatientSummary("Torres", "Ana", "1711234508", LocalDate(1960, 1, 1), allergies = "Penicilina", clinicId = 1)
        val row = record.listed()
        assertSame(record, record.reselect(row))
        val other = row.copy(document = "1711234516")
        assertSame(other, record.reselect(other))
        assertEquals(2, record.reselect(row.copy(clinicId = 2)).clinicId)
        assertSame(row, null.reselect(row))
    }
}
