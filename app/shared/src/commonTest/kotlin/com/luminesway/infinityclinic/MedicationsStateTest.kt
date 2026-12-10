package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.medications.MedicationError
import com.luminesway.infinityclinic.medications.medicationErrorText
import com.luminesway.infinityclinic.resources.*
import kotlin.test.Test
import kotlin.test.assertEquals

class MedicationsStateTest {
    @Test
    fun errorsMapToTexts() {
        val texts = medicationErrorText(setOf(MedicationError.INCOMPLETE), listOf("DUPLICATE"))
        assertEquals(listOf(Res.string.medication_error_incomplete, Res.string.medication_error_duplicate), texts)
    }
}
