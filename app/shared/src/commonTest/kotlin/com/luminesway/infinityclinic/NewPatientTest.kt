package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientError.*
import com.luminesway.infinityclinic.patients.step
import com.luminesway.infinityclinic.patients.NewPatientStep
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.MAX_NAME_PART
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.cleanName
import com.luminesway.infinityclinic.patients.validate
import com.luminesway.infinityclinic.patients.validateNewPatient
import com.luminesway.infinityclinic.patients.patientSteps
import com.luminesway.infinityclinic.patients.hasBaseline
import com.luminesway.infinityclinic.clinics.StaffType
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewPatientTest {
    private val today = LocalDate(2026, 12, 2)
    private val existing = setOf("0912345601")

    private fun errors(surname: String = "Torres", name: String = "Ana", document: String = "1700000001",
                       birth: LocalDate? = LocalDate(1990, 1, 1), sex: Sex? = Sex.FEMALE, email: String = "",
                       middle: String = "", review: Boolean = false, type: DocumentType? = null) =
        validateNewPatient(surname, "", name, middle, document, birth, sex, email, existing, today, nameNeedsReview = review, documentType = type)

    @Test
    fun onlyACedulaIsCheckedForItsCheckDigit() {
        // R-02: a cédula must pass modulo 10; a passport or refugee card has no check digit.
        assertEquals(emptySet(), errors(type = DocumentType.CEDULA))
        assertEquals(setOf(DOCUMENT_INVALID), errors(document = "1700000002", type = DocumentType.CEDULA))
        assertEquals(emptySet(), errors(document = "AB123456", type = DocumentType.PASAPORTE))
        assertEquals(emptySet(), errors(document = "1700000002")) // no type yet: from before R-02, not blocked
    }

    @Test
    fun validFormHasNoErrors() {
        assertEquals(emptySet(), errors())
        assertEquals(emptySet(), errors(email = "ana@correo.com"))
        // Born today is a fine date; as a minor, only the representative is missing (R-06), and on its own step.
        assertEquals(NewPatientStep.REPRESENTATIVE, errors(birth = today).single { it == REPRESENTATIVE_REQUIRED }.step)
        assertEquals(setOf(REPRESENTATIVE_REQUIRED), errors(birth = today))
    }

    @Test
    fun reportsEveryProblemAtOnce() {
        assertEquals(
            setOf(FIRST_SURNAME_REQUIRED, FIRST_NAME_REQUIRED, DOCUMENT_REQUIRED, BIRTH_DATE_REQUIRED),
            errors(surname = "", name = "  ", document = "", birth = null),
        )
        assertEquals(setOf(SEX_REQUIRED), errors(sex = null))
        assertEquals(setOf(DOCUMENT_TAKEN), errors(document = " 0912345601 "))
        assertEquals(setOf(BIRTH_DATE_FUTURE), errors(birth = LocalDate(2026, 12, 3)))
        assertEquals(setOf(EMAIL_INVALID), errors(email = "ana@correo"))
    }

    @Test
    fun onlyIdentificationBlocksTheFirstStep() {
        // An empty form only stops step 1; contact, emergency and health are optional.
        val all = errors(surname = "", name = "", document = "", birth = null, sex = null)
        assertEquals(setOf(NewPatientStep.IDENTITY), all.map { it.step }.toSet())
        assertEquals(NewPatientStep.CONTACT, errors(email = "x").single().step)
    }

    @Test
    fun namePartsHaveAMaximumAndOldNamesOnlyNeedTheFirstName() {
        assertEquals(emptySet(), errors(middle = "M".repeat(MAX_NAME_PART)))
        assertEquals(setOf(NAME_TOO_LONG), errors(middle = "M".repeat(MAX_NAME_PART + 1)))
        // R-01: a name from before the split is kept whole in the first name, without a surname, until reviewed.
        assertEquals(emptySet(), errors(surname = "", name = "Ana Torres Pérez", review = true))
        assertEquals(setOf(FIRST_NAME_REQUIRED), errors(surname = "", name = "", review = true))
    }

    @Test
    fun fullNameFollowsTheCedulaAndFillingTheSurnameClearsTheReview() {
        val p = PatientSummary(" torres ", "Ana", "1", LocalDate(1990, 1, 1), secondSurname = " ", middleName = "María", nameNeedsReview = true)
        val cleaned = p.cleaned()
        assertEquals("torres Ana María", cleaned.fullName)
        assertEquals(null, cleaned.secondSurname)
        assertEquals(false, cleaned.nameNeedsReview)
        assertEquals("AT", cleaned.initials)
        assertEquals(true, p.copy(firstSurname = "").cleaned().nameNeedsReview)
    }

    @Test
    fun representativeMayUseAPassport() {
        // R-06, R-02 (F3): a cédula (or no type, records from before F3), passport or refugee card; never "without document".
        val minor = PatientSummary(
            "Torres", "Luis", "1710034065", LocalDate(2020, 1, 1), sex = Sex.MALE, documentType = DocumentType.CEDULA,
            representativeName = "Rosa Torres", representativeRelation = "Madre", representativePhone = "0991234567",
        )
        fun errors(type: DocumentType?, doc: String) = minor.copy(representativeDocumentType = type, representativeDocument = doc).validate(emptySet(), today)
        assertTrue(errors(DocumentType.PASAPORTE, "AB123456").isEmpty())
        assertTrue(errors(DocumentType.REFUGIADO, "R-0012345").isEmpty())
        assertTrue(errors(null, "1710034065").isEmpty())
        assertEquals(setOf(REPRESENTATIVE_DOCUMENT_INVALID), errors(null, "AB123456"))
        assertEquals(setOf(REPRESENTATIVE_DOCUMENT_INVALID), errors(DocumentType.PASAPORTE, "A".repeat(33)))
        assertEquals(setOf(REPRESENTATIVE_DOCUMENT_INVALID), errors(DocumentType.SIN_DOCUMENTO, "12345678901234567"))
    }

    @Test
    fun cleansNames() =assertEquals("Ana Torres Vega", cleanName("  Ana   Torres  Vega "))

    @Test
    fun receptionNeverGetsTheHealthStepWhenCreatingOrEditing() {
        // R-21: the form (new or edit) has no health step for staff outside the health chain, the reception's case.
        val showClinical = StaffType.RECEPCION.seesClinical
        for (withRepresentative in listOf(false, true)) {
            assertFalse(NewPatientStep.HEALTH in patientSteps(showClinical, withRepresentative))
            assertTrue(NewPatientStep.HEALTH in patientSteps(StaffType.MEDICINA.seesClinical, withRepresentative))
        }
        // R-06: the representative step only when the patient needs one.
        assertEquals(
            listOf(NewPatientStep.IDENTITY, NewPatientStep.REPRESENTATIVE, NewPatientStep.CONTACT, NewPatientStep.EMERGENCY),
            patientSteps(showClinical, withRepresentative = true),
        )
    }

    @Test fun baselineIsEmptyUntilAnyClinicalFieldIsSet() {
        val p = PatientSummary(firstSurname = "T", firstName = "A", document = "1700000001", birthDate = LocalDate(1990, 1, 1))
        assertFalse(p.hasBaseline())
        assertFalse(p.copy(allergies = "  ").hasBaseline())
        assertTrue(p.copy(bloodType = "O+").hasBaseline())
    }
}
