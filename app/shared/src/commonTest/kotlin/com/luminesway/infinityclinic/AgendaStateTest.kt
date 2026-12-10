package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.AppointmentError
import com.luminesway.infinityclinic.agenda.AppointmentStatus
import com.luminesway.infinityclinic.agenda.BookingDraft
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.agenda.ScheduleError
import com.luminesway.infinityclinic.agenda.Slot
import com.luminesway.infinityclinic.agenda.WorkingHours
import com.luminesway.infinityclinic.agenda.actionsFor
import com.luminesway.infinityclinic.agenda.byDay
import com.luminesway.infinityclinic.agenda.scheduleErrorsFor
import com.luminesway.infinityclinic.agenda.weekOf
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgendaStateTest {
    private val clinic = Clinic(id = 1, name = "Norte", branches = listOf(Branch(id = 1, name = "Centro", address = "Av. 1")))
    private val reception = clinic.copy(role = Role.WORKER, myBranchId = 1, myStaffType = StaffType.RECEPCION)
    private val at8 = Appointment(1, "1700000001", "doc@c.com", LocalDateTime(2027, 1, 4, 8, 0), LocalDateTime(2027, 1, 4, 8, 20))
    private val before = LocalDateTime(2027, 1, 1, 0, 0)

    @Test fun weekStartsOnMonday() {
        assertEquals(LocalDate(2027, 1, 4), weekOf(LocalDate(2027, 1, 7)).first())
        assertEquals(LocalDate(2027, 1, 10), weekOf(LocalDate(2027, 1, 10)).last())
    }

    @Test fun cancelledGoLastInTheDay() {
        val cancelled = at8.copy(id = 1, status = AppointmentStatus.CANCELLED)
        val at9 = at8.copy(id = 2, start = LocalDateTime(2027, 1, 4, 9, 0), end = LocalDateTime(2027, 1, 4, 9, 20))
        val days = byDay(listOf(cancelled, at9), weekOf(LocalDate(2027, 1, 4)))
        assertEquals(listOf(2L, 1L), days.getValue(LocalDate(2027, 1, 4)).map { it.id })
        assertEquals(emptyList(), days.getValue(LocalDate(2027, 1, 5)))
    }

    @Test fun receptionIsNotOfferedStartButIsOfferedConfirmAndCancel() =
        assertEquals(listOf(AppointmentStatus.CONFIRMED, AppointmentStatus.CANCELLED), at8.actionsFor(reception, "recepcion@c.com", before))

    @Test fun theProfessionalIsOfferedStart() {
        val doc = clinic.copy(role = Role.WORKER, myBranchId = 1, myStaffType = StaffType.MEDICINA)
        assertTrue(AppointmentStatus.IN_PROGRESS in at8.actionsFor(doc, "doc@c.com", before))
        // Once it started, missing it is offered too.
        assertTrue(AppointmentStatus.NO_SHOW in at8.actionsFor(doc, "doc@c.com", at8.start))
    }

    @Test fun destinationsIncludeAgendaForEveryone() {
        assertTrue(Destination.AGENDA in destinationsFor(clinic))
        assertTrue(Destination.AGENDA in destinationsFor(reception))
    }

    @Test fun draftNeedsEveryStepBeforeItBecomesAnAppointment() {
        val slot = Slot(at8.start, at8.end)
        val draft = BookingDraft(document = "1700000001", professional = "doc@c.com", branchId = 1, date = at8.start.date)
        assertNull(draft.toAppointment())
        assertEquals(slot.start, draft.copy(slot = slot).toAppointment()?.start)
    }

    @Test fun draftNoteOver120IsAnError() =
        assertEquals(setOf(AppointmentError.NOTE_TOO_LONG), BookingDraft(note = "x".repeat(121)).errors())

    @Test fun editorErrorsComeFromCoreValidation() {
        val hours = listOf(
            WorkingHours(1, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(12, 0)),
            WorkingHours(1, DayOfWeek.MONDAY, LocalTime(11, 0), LocalTime(13, 0)),
        )
        assertEquals(setOf(ScheduleError.HOURS_OVERLAP), scheduleErrorsFor(ProfessionalSchedule("doc@c.com", hours), clinic.branches))
    }
}
