package com.luminesway.infinityclinic.reports

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F10 (R-21): the report's counts, its no-show rate and its CSV, which carries no patient data. */
class ReportTest {
    @Test fun noShowRateIsNullWithoutFinishedAppointments() {
        assertNull(noShowRate(0, 0))
        assertEquals(0.25, noShowRate(3, 1))
    }

    @Test fun rangeChecks() {
        val d = LocalDate(2027, 1, 10)
        assertEquals(emptySet(), reportRangeErrors(d, d))
        assertEquals(setOf(ReportError.RANGE_INVALID), reportRangeErrors(d, d.minus(1, DateTimeUnit.DAY)))
        assertEquals(setOf(ReportError.RANGE_INVALID), reportRangeErrors(d, d.plus(366, DateTimeUnit.DAY)))
        assertEquals(emptySet(), reportRangeErrors(d, d.plus(365, DateTimeUnit.DAY)))
    }

    @Test fun csvHasBomTotalsDaysAndProfessionals() {
        val r = ClinicReport(
            LocalDate(2027, 1, 4), LocalDate(2027, 1, 4), null, 2, 5,
            listOf(DayCount(LocalDate(2027, 1, 4), completed = 3, noShow = 1)), listOf(ProfessionalCount("a@c.com", "Dra. Ruiz", 4, 3, 1)),
        )
        val csv = r.toCsv()
        assertTrue(csv.startsWith("﻿"))
        assertContains(csv, "2027-01-04;0;3;0;1")
        assertContains(csv, "Dra. Ruiz;4;3;1;25%")
        assertContains(csv, "Consultas;5")
    }

    @Test fun csvLeavesConsultationsOutWhenNull() =
        assertFalse(ClinicReport(LocalDate(2027, 1, 4), LocalDate(2027, 1, 4), null, 0, null, emptyList(), emptyList()).toCsv().contains("Consultas"))

    @Test fun totalsAndRateOverTheRange() {
        val r = ClinicReport(
            LocalDate(2027, 1, 4), LocalDate(2027, 1, 5), null, 0, null,
            listOf(DayCount(LocalDate(2027, 1, 4), scheduled = 1, completed = 1, cancelled = 2), DayCount(LocalDate(2027, 1, 5), noShow = 1)), emptyList(),
        )
        assertEquals(5, r.totalAppointments)
        assertEquals(0.5, r.noShowRate)
        assertContains(r.toCsv(), "Inasistencia;50%")
    }

    @Test fun csvQuotesSeparatorsInNames() =
        assertContains(
            ClinicReport(LocalDate(2027, 1, 4), LocalDate(2027, 1, 4), null, 0, null, emptyList(), listOf(ProfessionalCount("a@c.com", "Ruiz; \"Ana\"", 0, 0, 0))).toCsv(),
            "\"Ruiz; \"\"Ana\"\"\";0;0;0;—",
        )
}
