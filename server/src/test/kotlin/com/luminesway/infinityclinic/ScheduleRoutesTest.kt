package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.agenda.ScheduleError
import com.luminesway.infinityclinic.agenda.Specialty
import com.luminesway.infinityclinic.agenda.WorkingHours
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** F8 (R-21): specialties are the administrator's; schedules belong to those who attend patients, edited by role. */
class ScheduleRoutesTest {
    private class Team(val admin: HttpClient, val clinic: Clinic, val people: Map<String, HttpClient>) {
        val base = "/clinics/${clinic.id}"
    }

    /** Admin (MEDICINA) with two branches; reception and a doctor in Centro, a branch head in Sur. */
    private suspend fun ApplicationTestBuilder.team(): Team {
        application { module(testDatabase()) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).body<Clinic>()
        val (centro, sur) = clinic.branches.map { it.id }
        val members = listOf(
            Member("recepcion@clinica.com", Role.WORKER, centro, staffType = StaffType.RECEPCION),
            Member("medico@clinica.com", Role.WORKER, centro, staffType = StaffType.MEDICINA),
            Member("jefe@clinica.com", Role.BRANCH_HEAD, sur, staffType = StaffType.ADMINISTRACION),
        )
        for (m in members) assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", m).status)
        return Team(admin, clinic, members.associate { it.email to signUp(it.email) })
    }

    private fun Team.hours(end: LocalTime = LocalTime(12, 0)) =
        ProfessionalSchedule("medico@clinica.com", listOf(WorkingHours(clinic.branches.first().id, DayOfWeek.MONDAY, LocalTime(8, 0), end)))

    @Test
    fun adminManagesSpecialtiesOthersOnlyRead() = testApplication {
        val t = team()
        val worker = t.people.getValue("medico@clinica.com")
        val made = t.admin.postJson("${t.base}/specialties", Specialty(name = "  Pediatría  "))
        assertEquals(HttpStatusCode.Created, made.status)
        val specialty = made.body<Specialty>()
        assertEquals("Pediatría", specialty.name)
        assertEquals(HttpStatusCode.Forbidden, worker.postJson("${t.base}/specialties", Specialty(name = "Otra")).status)
        assertEquals(listOf(specialty), worker.get("${t.base}/specialties").body<List<Specialty>>())
        assertEquals(HttpStatusCode.Forbidden, worker.delete("${t.base}/specialties/${specialty.id}").status)
        assertEquals(emptyList(), t.admin.delete("${t.base}/specialties/${specialty.id}").body<List<Specialty>>())
        assertEquals(emptyList(), worker.get("${t.base}/specialties").body<List<Specialty>>())
    }

    @Test
    fun schedulesListOnlyStaffWhoAttendPatients() = testApplication {
        val t = team()
        val list = t.people.getValue("recepcion@clinica.com").get("${t.base}/schedules").body<List<ProfessionalSchedule>>()
        assertEquals(listOf("admin@clinica.com", "medico@clinica.com"), list.map { it.email })
        assertEquals(StaffType.MEDICINA, list.last().staffType)
    }

    @Test
    fun whoMayEditASchedule() = testApplication {
        val t = team()
        val url = "${t.base}/schedules/medico@clinica.com"
        assertEquals(HttpStatusCode.OK, t.people.getValue("medico@clinica.com").putJson(url, t.hours()).status)
        assertEquals(HttpStatusCode.Forbidden, t.people.getValue("recepcion@clinica.com").putJson(url, t.hours()).status)
        assertEquals(HttpStatusCode.OK, t.admin.putJson(url, t.hours()).status)
        assertEquals(HttpStatusCode.Forbidden, t.people.getValue("jefe@clinica.com").putJson(url, t.hours()).status)
        // Reception has no agenda to edit.
        assertEquals(HttpStatusCode.NotFound, t.admin.putJson("${t.base}/schedules/recepcion@clinica.com", t.hours()).status)
    }

    @Test
    fun invalidScheduleIsRejectedWithItsErrors() = testApplication {
        val t = team()
        val url = "${t.base}/schedules/medico@clinica.com"
        t.admin.putJson(url, t.hours())
        val bad = t.admin.putJson(url, t.hours(end = LocalTime(8, 0)))
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertTrue(ScheduleError.HOURS_INVALID.name in bad.bodyAsText())
        assertEquals(LocalTime(12, 0), t.admin.get(url).body<ProfessionalSchedule>().hours.single().end)
    }
}
