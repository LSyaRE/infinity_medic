package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.ItemDraft
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionDraft
import com.luminesway.infinityclinic.consultations.PrescriptionItem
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
}
