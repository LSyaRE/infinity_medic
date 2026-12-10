package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.AppointmentError
import com.luminesway.infinityclinic.agenda.AppointmentEvent
import com.luminesway.infinityclinic.agenda.AppointmentService
import com.luminesway.infinityclinic.agenda.AppointmentStatus
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.agenda.Reschedule
import com.luminesway.infinityclinic.agenda.ScheduleBlock
import com.luminesway.infinityclinic.agenda.Slot
import com.luminesway.infinityclinic.agenda.StatusChange
import com.luminesway.infinityclinic.agenda.WorkingHours
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import org.jetbrains.exposed.v1.jdbc.Database
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** F8 (R-08, R-21, R-22): booking by real availability, no double booking, each move traced and allowed by role. */
class AppointmentRoutesTest {
    /** A Monday at least a week ahead, so the slots are never in the past whatever day the suite runs. */
    private val monday: LocalDate = com.luminesway.infinityclinic.patients.today().let { it.plus(DatePeriod(days = 7 + (8 - it.dayOfWeek.isoDayNumber) % 7)) }
    private fun at(h: Int, m: Int) = monday.atTime(h, m)
    private val doc = "1700000001"

    private class Fixture(val db: Database, val admin: HttpClient, val reception: HttpClient, val nurse: HttpClient, val clinic: Clinic) {
        val base = "/clinics/${clinic.id}"
        val branch = clinic.branches.first().id
    }

    private suspend fun ApplicationTestBuilder.fixture(catastrophic: Boolean = false): Fixture {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("doc@clinica.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA)))).body<Clinic>()
        val branch = clinic.branches.single().id
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "enfermera@clinica.com" to StaffType.ENFERMERIA)) {
            assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", Member(email, Role.WORKER, branch, staffType = type)).status)
        }
        val hours = listOf(WorkingHours(branch, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(9, 0)))
        for (email in listOf("doc@clinica.com", "enfermera@clinica.com")) {
            assertEquals(HttpStatusCode.OK, admin.putJson("/clinics/${clinic.id}/schedules/$email", ProfessionalSchedule(email, hours)).status)
        }
        val made = admin.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Luis", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = branch, catastrophic = catastrophic))
        assertEquals(HttpStatusCode.Created, made.status, made.bodyAsText())
        return Fixture(db, admin, signUp("recepcion@clinica.com"), signUp("enfermera@clinica.com"), clinic)
    }

    private fun Fixture.appointment(h: Int, m: Int, professional: String = "doc@clinica.com") =
        Appointment(branch, doc, professional, at(h, m), at(h, m).let { LocalDateTime(it.date, LocalTime.fromSecondOfDay(it.time.toSecondOfDay() + 20 * 60)) })

    private suspend fun Fixture.list(api: HttpClient = admin) = api.get("$base/appointments?from=$monday&to=$monday").body<List<Appointment>>()

    @Test
    fun receptionBooksAFreeSlotAndTheLogSaysSchedule() = testApplication {
        val f = fixture()
        val slots = f.reception.get("${f.base}/availability?professional=doc@clinica.com&branchId=${f.branch}&date=$monday").body<List<Slot>>()
        assertEquals(listOf(at(8, 0), at(8, 20), at(8, 40)), slots.map { it.start })
        val booked = f.reception.postJson("${f.base}/appointments", f.appointment(8, 20).copy(status = AppointmentStatus.COMPLETED, createdBy = "x"))
        assertEquals(HttpStatusCode.Created, booked.status, booked.bodyAsText())
        val a = booked.body<Appointment>()
        assertEquals(AppointmentStatus.SCHEDULED, a.status)
        assertEquals("recepcion@clinica.com", a.createdBy)
        assertEquals("Torres Luis", a.patientLabel)
        val log = f.admin.get("${f.base}/access-log").body<AccessLog>()
        assertTrue(log.entries.any { it.action == AccessAction.SCHEDULE && it.document == doc && it.email == "recepcion@clinica.com" })
        assertEquals(2, f.reception.get("${f.base}/availability?professional=doc@clinica.com&branchId=${f.branch}&date=$monday").body<List<Slot>>().size)
    }

    @Test
    fun doubleBookingIsRefused() = testApplication {
        val f = fixture()
        assertEquals(HttpStatusCode.Created, f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).status)
        val second = f.admin.postJson("${f.base}/appointments", f.appointment(8, 0))
        assertEquals(HttpStatusCode.Conflict, second.status)
        assertEquals(listOf(AppointmentError.SLOT_UNAVAILABLE.name), second.body<List<String>>())
        assertEquals(1, f.list().size)
    }

    @Test
    fun cancelledSlotCanBeBookedAgain() = testApplication {
        val f = fixture()
        val a = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).body<Appointment>()
        val noReason = f.reception.postJson("${f.base}/appointments/${a.id}/status", StatusChange(AppointmentStatus.CANCELLED))
        assertEquals(listOf(AppointmentError.REASON_REQUIRED.name), noReason.body<List<String>>())
        val cancelled = f.reception.postJson("${f.base}/appointments/${a.id}/status", StatusChange(AppointmentStatus.CANCELLED, "El paciente llamó"))
        assertEquals(HttpStatusCode.OK, cancelled.status)
        assertEquals("El paciente llamó", cancelled.body<Appointment>().cancelReason)
        assertEquals(HttpStatusCode.Created, f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).status)
        assertEquals(2, f.list().size) // the cancelled one is never deleted
    }

    @Test
    fun outOfHoursBookingIsRejected() = testApplication {
        val f = fixture()
        val early = f.reception.postJson("${f.base}/appointments", f.appointment(7, 40))
        assertEquals(HttpStatusCode.BadRequest, early.status)
        assertEquals(listOf(AppointmentError.SLOT_UNAVAILABLE.name), early.body<List<String>>())
        val odd = f.reception.postJson("${f.base}/appointments", f.appointment(8, 10))
        assertEquals(HttpStatusCode.BadRequest, odd.status)
        val hours = listOf(WorkingHours(f.branch, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(9, 0)))
        f.admin.putJson("${f.base}/schedules/doc@clinica.com", ProfessionalSchedule("doc@clinica.com", hours, listOf(ScheduleBlock(from = at(8, 0), to = at(8, 30)))))
        assertEquals(HttpStatusCode.BadRequest, f.reception.postJson("${f.base}/appointments", f.appointment(8, 20)).status)
        assertEquals(emptyList(), f.list())
    }

    @Test
    fun removedMemberOrDeletedPatientCannotBeBooked() = testApplication {
        val f = fixture()
        assertEquals(HttpStatusCode.Created, f.reception.postJson("${f.base}/appointments", f.appointment(8, 0, "enfermera@clinica.com")).status)
        assertEquals(HttpStatusCode.OK, f.admin.delete("${f.base}/members/enfermera@clinica.com").status)
        assertEquals(1, f.list().size)
        val again = f.admin.postJson("${f.base}/appointments", f.appointment(8, 20, "enfermera@clinica.com"))
        assertEquals(listOf(AppointmentError.PROFESSIONAL_NOT_FOUND.name), again.body<List<String>>())
        assertEquals(HttpStatusCode.OK, f.admin.delete("${f.base}/patients/$doc").status)
        val deleted = f.admin.postJson("${f.base}/appointments", f.appointment(8, 20))
        assertEquals(listOf(AppointmentError.PATIENT_NOT_FOUND.name), deleted.body<List<String>>())
        assertEquals("Torres Luis", f.list().single().patientLabel)
    }

    @Test
    fun healthWorkersSeeOnlyTheirOwnAgenda() = testApplication {
        val f = fixture()
        f.reception.postJson("${f.base}/appointments", f.appointment(8, 0))
        f.reception.postJson("${f.base}/appointments", f.appointment(8, 0, "enfermera@clinica.com"))
        assertEquals(listOf("enfermera@clinica.com"), f.list(f.nurse).map { it.professionalEmail })
        assertEquals(2, f.list(f.reception).size)
        // Health staff book only their own agenda.
        assertEquals(HttpStatusCode.Forbidden, f.nurse.postJson("${f.base}/appointments", f.appointment(8, 20)).status)
        val docs = f.list().single { it.professionalEmail == "doc@clinica.com" }
        assertEquals(HttpStatusCode.NotFound, f.nurse.get("${f.base}/appointments/${docs.id}/events").status)
        assertEquals(HttpStatusCode.BadRequest, f.admin.get("${f.base}/appointments?from=$monday&to=${monday.plus(DatePeriod(days = 31))}").status)
    }

    @Test
    fun onlyTheProfessionalStartsAndCompletes() = testApplication {
        val f = fixture()
        val a = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0, "enfermera@clinica.com")).body<Appointment>()
        val url = "${f.base}/appointments/${a.id}/status"
        assertEquals(HttpStatusCode.OK, f.reception.postJson(url, StatusChange(AppointmentStatus.CONFIRMED)).status)
        assertEquals(HttpStatusCode.Forbidden, f.reception.postJson(url, StatusChange(AppointmentStatus.IN_PROGRESS)).status)
        assertEquals(HttpStatusCode.Forbidden, f.admin.postJson(url, StatusChange(AppointmentStatus.IN_PROGRESS)).status)
        assertEquals(HttpStatusCode.OK, f.nurse.postJson(url, StatusChange(AppointmentStatus.IN_PROGRESS)).status)
        assertEquals(HttpStatusCode.OK, f.nurse.postJson(url, StatusChange(AppointmentStatus.COMPLETED)).status)
        val late = f.reception.postJson(url, StatusChange(AppointmentStatus.CANCELLED, "x"))
        assertEquals(HttpStatusCode.BadRequest, late.status)
        assertEquals(listOf(AppointmentError.TRANSITION_NOT_ALLOWED.name), late.body<List<String>>())
        // NO_SHOW before the start (next week) is refused.
        val b = f.reception.postJson("${f.base}/appointments", f.appointment(8, 20)).body<Appointment>()
        assertEquals(listOf(AppointmentError.NOT_YET_STARTED.name), f.reception.postJson("${f.base}/appointments/${b.id}/status", StatusChange(AppointmentStatus.NO_SHOW)).body<List<String>>())
    }

    @Test
    fun rescheduleKeepsTheTrail() = testApplication {
        val f = fixture()
        val a = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).body<Appointment>()
        f.reception.postJson("${f.base}/appointments/${a.id}/status", StatusChange(AppointmentStatus.CONFIRMED))
        val moved = f.reception.postJson("${f.base}/appointments/${a.id}/reschedule", Reschedule(at(8, 40), at(9, 0)))
        assertEquals(HttpStatusCode.OK, moved.status, moved.bodyAsText())
        assertEquals(AppointmentStatus.SCHEDULED, moved.body<Appointment>().status)
        assertEquals(at(8, 40), moved.body<Appointment>().start)
        val events = f.reception.get("${f.base}/appointments/${a.id}/events").body<List<AppointmentEvent>>()
        assertEquals(listOf(null, AppointmentStatus.SCHEDULED, AppointmentStatus.CONFIRMED), events.map { it.from })
        assertEquals(at(8, 0), events.last().oldStart)
        // The old slot is free again; a taken one can't be moved into.
        val other = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).body<Appointment>()
        assertEquals(HttpStatusCode.Conflict, f.reception.postJson("${f.base}/appointments/${other.id}/reschedule", Reschedule(at(8, 40), at(9, 0))).status)
    }

    /** A16: correcting the patient's document keeps their appointments, found by the new number and the old one. */
    @Test
    fun aDocumentCorrectionKeepsTheAppointments() = testApplication {
        val f = fixture()
        val a = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0)).body<Appointment>()
        val patient = f.admin.get("${f.base}/patients/$doc").body<PatientSummary>()
        val corrected = "1710034065"
        assertEquals(HttpStatusCode.OK, f.admin.putJson("${f.base}/patients/$doc", patient.copy(document = corrected)).status)
        for (asked in listOf(corrected, doc)) {
            val mine = f.reception.get("${f.base}/appointments?document=$asked").body<List<Appointment>>()
            assertEquals(listOf(a.id), mine.map { it.id }, asked)
            assertEquals(corrected, mine.single().document)
            assertEquals("Torres Luis", mine.single().patientLabel)
        }
        // Still movable: the status change finds the patient under the new document.
        assertEquals(HttpStatusCode.OK, f.reception.postJson("${f.base}/appointments/${a.id}/status", StatusChange(AppointmentStatus.CONFIRMED)).status)
    }

    @Test
    fun catastrophicPatientIsLabelledByDocument() = testApplication {
        val f = fixture(catastrophic = true)
        val booked = f.reception.postJson("${f.base}/appointments", f.appointment(8, 0))
        assertEquals(doc, booked.body<Appointment>().patientLabel)
        val body = f.reception.get("${f.base}/appointments?from=$monday&to=$monday").bodyAsText()
        assertFalse("Torres" in body || "Luis" in body, body)
    }

    @Test
    fun galapagosNowUsesItsOwnZone() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("doc@clinica.com")
        val branches = listOf(Branch(name = "Isla", address = "Av. Charles Darwin", province = Province.GALAPAGOS), Branch(name = "Quito", address = "Av. 1", province = Province.PICHINCHA))
        val created = admin.postJson("/clinics", Clinic(name = "Norte", branches = branches)).body<Clinic>()
        val (isla, quito) = created.branches.map { it.id }
        val day = LocalDate(2027, 1, 4) // a Monday
        val hours = listOf(
            WorkingHours(isla, DayOfWeek.MONDAY, LocalTime(23, 0), LocalTime(23, 50), slotMinutes = 10),
        )
        admin.putJson("/clinics/${created.id}/schedules/doc@clinica.com", ProfessionalSchedule("doc@clinica.com", hours))
        admin.postJson("/clinics/${created.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Luis", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = isla))
        val service = AppointmentService(db)
        val clinic = ClinicService(db).get("doc@clinica.com", created.id)!!
        val before = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()
        val now = Instant.parse("2027-01-05T05:30:00Z").toEpochMilli() // 23:30 of the 4th in Galápagos, 00:30 of the 5th on the mainland
        fun book(h: Int, m: Int) = (service.book(clinic, listOf(clinic.id), Appointment(isla, doc, "doc@clinica.com", day.atTime(h, m), day.atTime(h, m + 10)), "doc@clinica.com", before) as AppointmentService.Outcome.Done).appointment
        val at23 = book(23, 0)
        val at2340 = book(23, 40)
        assertTrue(service.change(clinic, listOf(clinic.id), at23.id, StatusChange(AppointmentStatus.NO_SHOW), "doc@clinica.com", now) is AppointmentService.Outcome.Done)
        assertEquals(
            AppointmentService.Outcome.Rejected(setOf(AppointmentError.NOT_YET_STARTED)),
            service.change(clinic, listOf(clinic.id), at2340.id, StatusChange(AppointmentStatus.NO_SHOW), "doc@clinica.com", now),
        )
        // Free slots are offered from Galápagos' now too: at 23:30 there, only 23:30 and 23:40 are left.
        assertEquals(listOf(day.atTime(23, 30)), service.availability(clinic, "doc@clinica.com", isla, day, now).map { it.start })
        // On the mainland at that instant the 4th is already over.
        admin.putJson("/clinics/${created.id}/schedules/doc@clinica.com", ProfessionalSchedule("doc@clinica.com", hours.map { it.copy(branchId = quito) }))
        assertEquals(emptyList(), service.availability(clinic, "doc@clinica.com", quito, day, now))
    }
}
