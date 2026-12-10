package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionError
import com.luminesway.infinityclinic.consultations.PrescriptionItem
import com.luminesway.infinityclinic.consultations.PrescriptionStatus
import com.luminesway.infinityclinic.consultations.mayBeReplacedBy
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.consultations.quantityText
import com.luminesway.infinityclinic.consultations.validate
import com.luminesway.infinityclinic.patients.DocumentType
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R-43, verified parts only: LOS arts. 7 g and 168, ACESS‑2022‑0046. */
class PrescriptionTest {
    private val item = PrescriptionItem("Paracetamol", null, "500 mg", "tableta", "oral", "tabletas", "1 tableta", "cada 8 horas", 5, quantityAmount = 20)

    @Test
    fun aCompletePrescriptionIsValid() {
        assertEquals(emptySet(), Prescription(1, listOf(item, item.copy(genericName = "Ibuprofeno", brandName = "Advil"))).validate())
    }

    @Test
    fun genericNameAndEveryFieldAreRequired() {
        assertEquals(setOf(PrescriptionError.NO_ITEMS), Prescription(1).validate())
        assertEquals(setOf(PrescriptionError.ITEM_INCOMPLETE), Prescription(1, listOf(item.copy(genericName = " "))).validate())
        assertEquals(setOf(PrescriptionError.DURATION_INVALID), Prescription(1, listOf(item.copy(durationDays = 0))).validate())
        assertEquals(null, Prescription(1, listOf(item.copy(brandName = "  "))).cleaned().items.single().brandName)
    }

    @Test
    fun controlledIsOneMedicineForAtMost90Days() {
        assertEquals(emptySet(), Prescription(1, listOf(item.copy(durationDays = 90)), controlled = true).validate())
        assertEquals(setOf(PrescriptionError.CONTROLLED_ONE_ITEM), Prescription(1, listOf(item, item), controlled = true).validate())
        assertEquals(setOf(PrescriptionError.CONTROLLED_OVER_90_DAYS), Prescription(1, listOf(item.copy(durationDays = 91)), controlled = true).validate())
        // Without the flag, neither limit applies.
        assertEquals(emptySet(), Prescription(1, listOf(item.copy(durationDays = 91), item)).validate())
    }

    @Test
    fun controlledNeedsAnIdDocument() {
        // R-43 (C09, decision 5): cédula, passport or refugee card are fine; SIN_DOCUMENTO isn't. By type, not number (C34).
        val controlled = Prescription(1, listOf(item), controlled = true)
        for (type in listOf(DocumentType.CEDULA, DocumentType.PASAPORTE, DocumentType.REFUGIADO, null)) assertEquals(emptySet(), controlled.validate(type), "$type")
        assertEquals(setOf(PrescriptionError.CONTROLLED_NO_DOCUMENT), controlled.validate(DocumentType.SIN_DOCUMENTO))
        assertEquals(emptySet(), Prescription(1, listOf(item)).validate(DocumentType.SIN_DOCUMENTO)) // only controlled ones
    }

    @Test
    fun onlyTheAuthorOrTheClinicAdminVoids() {
        // R-43 (C09, decision 4).
        val p = Prescription(1, listOf(item), authorEmail = "doc@clinica.com")
        assertTrue(p.mayBeReplacedBy("Doc@Clinica.com", isClinicAdmin = false))
        assertTrue(p.mayBeReplacedBy("admin@clinica.com", isClinicAdmin = true))
        assertFalse(p.mayBeReplacedBy("otro@clinica.com", isClinicAdmin = false))
    }

    @Test
    fun voidingNeedsTheOriginalAndNoItems() {
        assertEquals(setOf(PrescriptionError.ORIGINAL_REQUIRED), Prescription(1, status = PrescriptionStatus.ANULADA).validate())
        assertEquals(emptySet(), Prescription(1, status = PrescriptionStatus.ANULADA, replacesId = 3).validate())
    }

    @Test
    fun onlyMedicineDentistryAndObstetricsPrescribe() {
        assertEquals(setOf(StaffType.MEDICINA, StaffType.ODONTOLOGIA, StaffType.OBSTETRICIA), StaffType.entries.filter { it.prescribes }.toSet())
        assertTrue(!StaffType.ENFERMERIA.prescribes && !StaffType.RECEPCION.prescribes)
    }

    @Test
    fun quantityAmountMustBeOneTo999() {
        // R-43, AM 0031-2020 art. 6: the quantity in numbers and words; numberToSpanishWords covers 0..999.
        fun with(n: Int?) = Prescription(1, listOf(item.copy(quantityAmount = n))).validate()
        assertContains(with(null), PrescriptionError.QUANTITY_AMOUNT_INVALID)
        assertContains(with(0), PrescriptionError.QUANTITY_AMOUNT_INVALID)
        assertContains(with(1000), PrescriptionError.QUANTITY_AMOUNT_INVALID)
        assertTrue(with(21).isEmpty())
        assertTrue(Prescription(1, listOf(item.copy(quantityAmount = null))).validate(allowLegacy = true).isEmpty())
    }

    @Test
    fun quantityTextSpellsTheAmount() {
        assertEquals("21 (veintiuno) cápsulas", item.copy(quantity = "cápsulas", quantityAmount = 21).quantityText())
        assertEquals("21 cápsulas", item.copy(quantity = "21 cápsulas", quantityAmount = null).quantityText())
    }

    @Test
    fun notesAreTrimmedAndCapped() {
        assertNull(Prescription(1, listOf(item), warningSigns = "  ").cleaned().warningSigns)
        assertEquals("Fiebre", Prescription(1, listOf(item), recommendations = " Fiebre ").cleaned().recommendations)
        assertContains(Prescription(1, listOf(item), recommendations = "x".repeat(1001)).validate(), PrescriptionError.NOTE_TOO_LONG)
    }

    @Test
    fun prescriptionsStoredBeforeF3StillDecode() {
        val old = """[{"genericName":"Amoxicilina","concentration":"500 mg","form":"cápsula","route":"oral","quantity":"21 cápsulas","dose":"1","frequency":"c/8h","durationDays":7}]"""
        val decoded = Json.decodeFromString<List<PrescriptionItem>>(old).single()
        assertNull(decoded.quantityAmount)
        assertFalse(decoded.antimicrobial)
    }
}
