package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSection
import com.luminesway.infinityclinic.patients.visibleSections
import kotlin.test.Test
import kotlin.test.assertEquals

class PatientSectionsTest {
    @Test fun visibleSectionsHidesClinicalForReception() {
        assertEquals(listOf(PatientSection.PERSONAL, PatientSection.APPOINTMENTS), visibleSections(showClinical = false))
    }

    @Test fun healthStaffSeesEverySection() {
        assertEquals(PatientSection.entries, visibleSections(showClinical = true))
    }
}
