package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.RestCertificate
import com.luminesway.infinityclinic.consultations.RestCertificateError
import com.luminesway.infinityclinic.consultations.maxRestDays
import com.luminesway.infinityclinic.consultations.validate
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** R-44: rest certificates for the IESS. */
class RestCertificateTest {
    private val flu = Diagnosis("J06.9", "Infección aguda de las vías respiratorias superiores", DiagnosisKind.DEFINITIVO)
    private val caries = Diagnosis("K02.1", "Caries de la dentina", DiagnosisKind.DEFINITIVO)
    private fun cert(days: Int, dx: Diagnosis = flu) =
        RestCertificate(1, LocalDate(2026, 12, 1), LocalDate(2026, 12, 1 + days - 1), dx)
    /** Seen and issued on the day rest starts. */
    private fun RestCertificate.check(staffType: StaffType, specialty: String?, typology: Typology?, dx: List<Diagnosis>) =
        validate(staffType, specialty, typology, dx, attendedOn = LocalDate(2026, 12, 1), issuedOn = LocalDate(2026, 12, 1))

    @Test
    fun spellsNumbersInSpanish() {
        val expected = mapOf(
            0 to "cero", 1 to "uno", 3 to "tres", 15 to "quince", 16 to "dieciséis", 21 to "veintiuno", 22 to "veintidós",
            30 to "treinta", 31 to "treinta y uno", 99 to "noventa y nueve", 100 to "cien", 101 to "ciento uno",
            555 to "quinientos cincuenta y cinco", 700 to "setecientos",
        )
        expected.forEach { (n, words) -> assertEquals(words, numberToSpanishWords(n), "$n") }
    }

    @Test
    fun daysCountBothEnds() {
        assertEquals(1, cert(1).days)
        assertEquals(3, RestCertificate(1, LocalDate(2026, 12, 30), LocalDate(2027, 1, 1), flu).days)
    }

    @Test
    fun maximumDaysFollowTheIessTable() {
        assertEquals(3, maxRestDays(StaffType.MEDICINA, null, Typology.HEALTH_CENTER_A))
        assertEquals(3, maxRestDays(StaffType.MEDICINA, null, Typology.GENERAL_HOSPITAL)) // general practitioner, 2nd level
        assertEquals(3, maxRestDays(StaffType.MEDICINA, "Pediatría", Typology.GENERAL_PRACTICE)) // 1st level: no specialist limit
        assertEquals(7, maxRestDays(StaffType.MEDICINA, "Pediatría", Typology.SPECIALTY_CENTER))
        assertEquals(7, maxRestDays(StaffType.MEDICINA, "Cardiología", Typology.SPECIALIZED_HOSPITAL))
        assertEquals(15, maxRestDays(StaffType.MEDICINA, "Cirugía", Typology.DAY_HOSPITAL, hospitalized = true))
        assertEquals(30, maxRestDays(StaffType.MEDICINA, "Cirugía", Typology.GENERAL_HOSPITAL, hospitalized = true))
        assertEquals(3, maxRestDays(StaffType.MEDICINA, null, null, hospitalized = true)) // unknown typology: lowest
        assertEquals(3, maxRestDays(StaffType.OBSTETRICIA, "Obstetricia", Typology.GENERAL_HOSPITAL, hospitalized = true))
        assertEquals(null, maxRestDays(StaffType.ENFERMERIA, null, Typology.GENERAL_HOSPITAL))
        assertEquals(null, maxRestDays(StaffType.RECEPCION, null, null))
    }

    @Test
    fun rejectsFourDaysForAnOutpatientGeneralPractitioner() {
        val check = { c: RestCertificate -> c.check(StaffType.MEDICINA, null, Typology.HEALTH_CENTER_A, listOf(flu)) }
        assertEquals(emptySet(), check(cert(3)))
        assertEquals(setOf(RestCertificateError.TOO_MANY_DAYS), check(cert(4)))
    }

    @Test
    fun rejectsBadDatesForeignDiagnosesDentistsOutsideOralHealthAndNonIssuers() {
        val c = cert(2)
        assertEquals(setOf(RestCertificateError.DATES_INVALID), c.copy(to = LocalDate(2026, 11, 30)).check(StaffType.MEDICINA, null, null, listOf(flu)))
        assertEquals(setOf(RestCertificateError.DIAGNOSIS_NOT_IN_CONSULTATION), c.check(StaffType.MEDICINA, null, null, listOf(caries)))
        assertEquals(setOf(RestCertificateError.NOT_ORAL_HEALTH), c.check(StaffType.ODONTOLOGIA, null, null, listOf(flu)))
        assertEquals(emptySet(), cert(2, caries).check(StaffType.ODONTOLOGIA, null, null, listOf(caries)))
        assertEquals(setOf(RestCertificateError.NOT_ALLOWED), c.check(StaffType.PSICOLOGIA, null, null, listOf(flu)))
        val stay = c.copy(hospitalizedFrom = LocalDate(2026, 11, 28))
        assertEquals(setOf(RestCertificateError.HOSPITALIZATION_INVALID), stay.check(StaffType.MEDICINA, null, null, listOf(flu)))
        val birth = stay.copy(hospitalizedTo = LocalDate(2026, 11, 30), deliveredOn = LocalDate(2026, 11, 29))
        assertEquals(emptySet(), birth.check(StaffType.MEDICINA, null, null, listOf(flu)))
    }

    @Test
    fun restStartsBetweenTheVisitAndTheDayItIsIssued() {
        val seen = LocalDate(2026, 11, 27)
        val issued = LocalDate(2026, 12, 1)
        val check = { from: LocalDate ->
            RestCertificate(1, from, from, flu).validate(StaffType.MEDICINA, null, null, listOf(flu), seen, issued)
        }
        assertEquals(emptySet(), check(seen)) // a past visit: rest from that day, issued later
        assertEquals(emptySet(), check(issued))
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 11, 26))) // before the visit
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 12, 2))) // ahead
        // The day limit counts from the start, not from the day it is issued.
        val long = RestCertificate(1, seen, LocalDate(2026, 11, 30), flu)
        assertEquals(setOf(RestCertificateError.TOO_MANY_DAYS), long.validate(StaffType.MEDICINA, null, null, listOf(flu), seen, issued))
        val discharge = RestCertificate(1, seen, seen, flu, hospitalizedFrom = seen, hospitalizedTo = LocalDate(2026, 12, 2))
        assertEquals(setOf(RestCertificateError.HOSPITALIZATION_INVALID), discharge.validate(StaffType.MEDICINA, null, null, listOf(flu), seen, issued))
    }

    @Test
    fun restMayStartTheDayAfterTheVisitEvenIfIssuedTheSameDay() {
        // R-44, C09 question 9: seen at night and issued at once, rest starts the next morning at most.
        val seen = LocalDate(2026, 12, 3)
        val check = { from: LocalDate ->
            RestCertificate(1, from, from, flu).validate(StaffType.MEDICINA, null, null, listOf(flu), seen, seen)
        }
        assertEquals(emptySet(), check(seen))
        assertEquals(emptySet(), check(LocalDate(2026, 12, 4)))
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 12, 5)))
        assertEquals(setOf(RestCertificateError.START_OUT_OF_RANGE), check(LocalDate(2026, 12, 2)))
    }
}
