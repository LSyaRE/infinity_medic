package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionError
import com.luminesway.infinityclinic.consultations.PrescriptionItem
import com.luminesway.infinityclinic.consultations.PrescriptionStatus
import com.luminesway.infinityclinic.consultations.mayBeReplacedBy
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.consultations.validate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R-43, verified parts only: LOS arts. 7 g and 168, ACESS‑2022‑0046. */
class PrescriptionTest {
    private val item = PrescriptionItem("Paracetamol", null, "500 mg", "tableta", "oral", "20", "1 tableta", "cada 8 horas", 5)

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
        // R-43 (C09, decision 5): cédula, passport or refugee card are fine; the temporary 17-digit code isn't.
        val controlled = Prescription(1, listOf(item), controlled = true)
        for (document in listOf("1710034065", "AB123456", "12345678901234567X")) assertEquals(emptySet(), controlled.validate(document), document)
        assertEquals(setOf(PrescriptionError.CONTROLLED_NO_DOCUMENT), controlled.validate(" 12345678901234567 "))
        assertEquals(emptySet(), Prescription(1, listOf(item)).validate("12345678901234567")) // only controlled ones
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
}
