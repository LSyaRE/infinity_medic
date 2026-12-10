package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.ItemDraft
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionDraft
import com.luminesway.infinityclinic.consultations.PrescriptionItem
import com.luminesway.infinityclinic.consultations.medicationSuggestions
import com.luminesway.infinityclinic.consultations.withMedication
import com.luminesway.infinityclinic.medications.Medication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** R-43 (F3): the prescription form sends the quantity as a number, the antimicrobial flag and the indications. */
class PrescriptionDraftTest {
    @Test
    fun draftCarriesTheNewFields() {
        val p = PrescriptionDraft(
            1,
            items = listOf(ItemDraft(generic = "Amoxicilina", amount = " 21 ", quantity = "cápsulas", antimicrobial = true, days = "7")),
            warningSigns = "Fiebre", recommendations = "",
        ).toPrescription()
        assertEquals(21, p.items.single().quantityAmount)
        assertTrue(p.items.single().antimicrobial)
        assertEquals("Fiebre", p.warningSigns)
        assertNull(p.recommendations)
    }

    @Test
    fun reissuingALegacyPrescriptionAsksForTheAmount() {
        val legacy = PrescriptionItem("Amoxicilina", null, "500 mg", "cápsula", "oral", "21 cápsulas", "1", "c/8h", 7)
        val draft = PrescriptionDraft.of(Prescription(1, listOf(legacy), id = 5, warningSigns = "Fiebre"), 1)
        assertEquals("", draft.items.single().amount)
        assertEquals("Fiebre", draft.warningSigns)
        assertNull(draft.toPrescription().items.single().quantityAmount)
    }

    private val amoxicillin = Medication("Amoxicilina", null, "500 mg", "cápsula", "oral", "cápsulas", antimicrobial = true)

    @Test
    fun pickingFillsCatalogFieldsAndKeepsPatientOnes() {
        val i = ItemDraft(dose = "1", frequency = "cada 8 h", days = "7", amount = "21").withMedication(amoxicillin)
        assertEquals("Amoxicilina", i.generic)
        assertEquals("cápsulas", i.quantity)
        assertTrue(i.antimicrobial)
        assertEquals("1", i.dose)
        assertEquals("7", i.days)
        assertEquals("21", i.amount)
    }

    @Test
    fun blankQueryHasNoSuggestions() = assertEquals(emptyList(), medicationSuggestions(listOf(amoxicillin), " "))

    @Test
    fun suggestionsCapAtEight() {
        val many = List(20) { amoxicillin.copy(concentration = "$it mg") }
        assertEquals(8, medicationSuggestions(many, "amox").size)
    }

    @Test
    fun typingAfterPickKeepsText() {
        assertEquals("Amoxicilina + ácido clavulánico", ItemDraft().withMedication(amoxicillin).copy(generic = "Amoxicilina + ácido clavulánico").generic)
    }
}
