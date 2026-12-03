package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientError.*
import com.luminesway.infinityclinic.patients.step
import com.luminesway.infinityclinic.patients.NewPatientStep
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.cleanName
import com.luminesway.infinityclinic.patients.validateNewPatient
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class NewPatientTest {
    private val today = LocalDate(2026, 12, 2)
    private val existing = setOf("0912345601")

    private fun errors(name: String = "Ana Torres", document: String = "1700000001",
                       birth: LocalDate? = LocalDate(1990, 1, 1), sex: Sex? = Sex.FEMALE, email: String = "") =
        validateNewPatient(name, document, birth, sex, email, existing, today)

    @Test
    fun validFormHasNoErrors() {
        assertEquals(emptySet(), errors())
        assertEquals(emptySet(), errors(email = "ana@correo.com"))
        assertEquals(emptySet(), errors(birth = today)) // born today is fine
    }

    @Test
    fun reportsEveryProblemAtOnce() {
        assertEquals(setOf(NAME_REQUIRED, DOCUMENT_REQUIRED, BIRTH_DATE_REQUIRED), errors(name = "  ", document = "", birth = null))
        assertEquals(setOf(SEX_REQUIRED), errors(sex = null))
        assertEquals(setOf(DOCUMENT_TAKEN), errors(document = " 0912345601 "))
        assertEquals(setOf(BIRTH_DATE_FUTURE), errors(birth = LocalDate(2026, 12, 3)))
        assertEquals(setOf(EMAIL_INVALID), errors(email = "ana@correo"))
    }

    @Test
    fun onlyIdentificationBlocksTheFirstStep() {
        // An empty form only stops step 1; contact, emergency and health are optional.
        val all = errors(name = "", document = "", birth = null, sex = null)
        assertEquals(setOf(NewPatientStep.IDENTITY), all.map { it.step }.toSet())
        assertEquals(NewPatientStep.CONTACT, errors(email = "x").single().step)
    }

    @Test
    fun cleansNames() = assertEquals("Ana Torres Vega", cleanName("  Ana   Torres  Vega "))
}
