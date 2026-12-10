package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.PersonalGroup
import com.luminesway.infinityclinic.patients.personalFacts
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.personal_contact_erased
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PatientPersonalTest {
    private val p = PatientSummary(
        firstSurname = "Torres", firstName = "Ana", document = "1700000001",
        birthDate = LocalDate(1990, 1, 1), phone = "0999999999", allergies = "Penicilina",
    )

    @Test fun personalFactsLeaveOutClinicalAndBlankFields() {
        val values = personalFacts(p, nameShown = true).values.flatten().map { it.value }
        assertFalse("Penicilina" in values) // R-21: clinical data is another section
        assertTrue("0999999999" in values)
        assertTrue(personalFacts(p, true)[PersonalGroup.EMERGENCY].isNullOrEmpty())
    }

    @Test fun personalFactsShowDocumentForHiddenCatastrophic() {
        val values = personalFacts(p.copy(catastrophic = true), nameShown = false).values.flatten().map { it.value }
        assertFalse(values.any { "Ana" in it })
        assertTrue("1700000001" in values)
    }

    @Test fun personalFactsMarkErasedContact() {
        val facts = personalFacts(p.withoutContact().copy(contactErasedAt = 1L), true)[PersonalGroup.CONTACT]!!
        assertEquals(Res.string.personal_contact_erased, facts.single().label)
    }
}
