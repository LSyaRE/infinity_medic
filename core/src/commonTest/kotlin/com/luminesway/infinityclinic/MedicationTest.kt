package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.medications.MedicationError
import com.luminesway.infinityclinic.medications.editsMedications
import com.luminesway.infinityclinic.medications.matchKey
import com.luminesway.infinityclinic.medications.matches
import com.luminesway.infinityclinic.medications.validate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MedicationTest {
    @Test
    fun blankFieldsAreIncomplete() {
        assertEquals(setOf(MedicationError.INCOMPLETE), Medication("Paracetamol", null, " ", "tableta", "oral", "tabletas").validate())
    }

    @Test
    fun longTextIsTooLong() {
        assertTrue(MedicationError.TOO_LONG in Medication("a".repeat(81), null, "1 mg", "tableta", "oral", "tabletas").validate())
    }

    @Test
    fun cleanedTrimsAndNullsBlankBrand() {
        val m = Medication(" Ibuprofeno ", "  ", "400 mg", "tableta", "oral", "tabletas").cleaned()
        assertEquals("Ibuprofeno", m.genericName)
        assertNull(m.brandName)
    }

    @Test
    fun matchKeyIgnoresAccentsAndCase() {
        assertEquals(
            Medication("Ácido fólico", null, "1 mg", "Tableta", "oral", "tabletas").matchKey(),
            Medication("acido FOLICO", null, "1 mg", "tableta", "oral", "tabletas").matchKey(),
        )
    }

    @Test
    fun matchesByWordsInGenericOrBrand() {
        val m = Medication("Amoxicilina", "Amoxil", "500 mg", "cápsula", "oral", "cápsulas")
        assertTrue(m.matches("AMOXIL"))
        assertTrue(m.matches("amoxi"))
        assertFalse(m.matches("ibup"))
    }

    @Test
    fun onlyPrescribersAndAdminEdit() {
        assertFalse(Clinic(name = "x", role = Role.WORKER, myStaffType = StaffType.RECEPCION).editsMedications)
        assertTrue(Clinic(name = "x", role = Role.WORKER, myStaffType = StaffType.MEDICINA).editsMedications)
        assertTrue(Clinic(name = "x", role = Role.ADMIN, myStaffType = StaffType.ADMINISTRACION).editsMedications)
    }
}
