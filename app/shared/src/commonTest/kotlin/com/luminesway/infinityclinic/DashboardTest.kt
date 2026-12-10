package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.dashboard.DashboardSection
import com.luminesway.infinityclinic.dashboard.barHeights
import com.luminesway.infinityclinic.dashboard.dashboardSections
import com.luminesway.infinityclinic.dashboard.formatRate
import com.luminesway.infinityclinic.reports.DayCount
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** F10: the dashboard's bars, its rate and which sections each role gets (R-21, R-50). */
class DashboardTest {
    private val today = LocalDate(2027, 1, 4)
    private fun day(total: Int) = DayCount(today, completed = total)
    private val clinic = Clinic(id = 1, name = "Norte", branches = listOf(Branch(id = 1, name = "Centro", address = "Av. 1")))

    @Test fun barsAreProportionalAndEmptyDaysAreZero() =
        assertEquals(listOf(100f, 50f, 0f), barHeights(listOf(day(total = 4), day(total = 2), day(total = 0)), 100f))

    @Test fun allEmptyDaysDoNotDivideByZero() = assertEquals(listOf(0f, 0f), barHeights(listOf(day(0), day(0)), 100f))

    @Test fun rateFormatting() {
        assertEquals("—", formatRate(null))
        assertEquals("25 %", formatRate(0.25))
    }

    @Test fun workerSeesOnlyTheirDay() {
        val nurse = clinic.copy(role = Role.WORKER, myBranchId = 1, myStaffType = StaffType.ENFERMERIA)
        assertEquals(listOf(DashboardSection.MY_DAY), dashboardSections(nurse, today))
        val reception = clinic.copy(role = Role.WORKER, myBranchId = 1, myStaffType = StaffType.RECEPCION)
        assertEquals(listOf(DashboardSection.MY_DAY), dashboardSections(reception, today)) // their branch's day
    }

    @Test fun adminWithExpiringPermitSeesPermits() {
        val due = clinic.copy(branches = listOf(Branch(id = 1, name = "Centro", address = "Av. 1", permitExpiresOn = LocalDate(2027, 1, 20))))
        assertEquals(listOf(DashboardSection.MY_DAY, DashboardSection.PERMITS, DashboardSection.METRICS), dashboardSections(due, today))
        assertEquals(listOf(DashboardSection.MY_DAY, DashboardSection.METRICS), dashboardSections(clinic, today))
    }

    @Test fun receptionHeadSeesMetricsButNotMyDay() {
        val head = clinic.copy(role = Role.BRANCH_HEAD, myBranchId = 1, myStaffType = StaffType.RECEPCION)
        assertEquals(listOf(DashboardSection.METRICS), dashboardSections(head, today))
    }
}
