package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.AppointmentStatus
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.reports.ClinicReport
import com.luminesway.infinityclinic.reports.ReportService
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F10 (R-21, R-22): the clinic's counts, scoped by role, without any patient identifier; the CSV is an EXPORT. */
class ReportRoutesTest {
    private val monday = LocalDate(2027, 1, 4)
    private val doc = "1700000001"

    private class Fixture(val db: Database, val admin: HttpClient, val head: HttpClient, val reception: HttpClient, val clinic: Clinic) {
        val base = "/clinics/${clinic.id}"
        val centro = clinic.branches[0].id
        val norte = clinic.branches[1].id
        val island = clinic.branches[2].id
    }

    private suspend fun ApplicationTestBuilder.fixture(catastrophic: Boolean = false): Fixture {
        val db = testDatabase()
        application { module(db) }
        val admin = signUp("doc@clinica.com")
        admin.putJson("/auth/profile", Profile(name = "Dra. Ruiz"))
        val clinic = admin.postJson(
            "/clinics",
            Clinic(name = "Norte", branches = listOf(
                Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA), Branch(name = "Norte", address = "Av. 2", province = Province.PICHINCHA),
                Branch(name = "Isla", address = "Av. Charles Darwin", province = Province.GALAPAGOS),
            )),
        ).body<Clinic>()
        val (centro, norte) = clinic.branches.map { it.id }
        assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", Member("jefe@clinica.com", Role.BRANCH_HEAD, norte, staffType = StaffType.RECEPCION)).status)
        assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", Member("recepcion@clinica.com", Role.WORKER, centro, staffType = StaffType.RECEPCION)).status)
        val made = admin.postJson(
            "/clinics/${clinic.id}/patients",
            PatientSummary(firstSurname = "Torres", firstName = "Luis", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = centro, catastrophic = catastrophic),
        )
        assertEquals(HttpStatusCode.Created, made.status, made.bodyAsText())
        return Fixture(db, admin, signUp("jefe@clinica.com"), signUp("recepcion@clinica.com"), clinic)
    }

    private fun Fixture.appointment(branch: Long, professional: String, status: AppointmentStatus, day: LocalDate = monday, hour: Int = 8) = transaction(db) {
        Appointments.insert {
            it[clinicId] = clinic.id
            it[branchId] = branch
            it[document] = doc
            it[professionalEmail] = professional
            it[start] = "${day}T%02d:00".format(hour)
            it[end] = "${day}T%02d:20".format(hour)
            it[Appointments.status] = status.name
            it[createdBy] = "doc@clinica.com"
            it[createdAt] = 0
        }
    }

    private fun Fixture.consultation(branch: Long, attendedAt: Long, replaces: Long? = null): Long = transaction(db) {
        Consultations.insert {
            it[clinicId] = clinic.id
            it[document] = doc
            it[branchId] = branch
            it[authorEmail] = "doc@clinica.com"
            it[createdAt] = attendedAt
            it[Consultations.attendedAt] = attendedAt
            it[reason] = "Control"
            it[vitals] = "{}"
            it[replacesId] = replaces
        }[Consultations.id]
    }

    private suspend fun Fixture.report(api: HttpClient = admin, from: LocalDate = monday, to: LocalDate = monday) =
        api.get("$base/reports?from=$from&to=$to")

    @Test
    fun emptyClinicReportsZerosAndNoRate() = testApplication {
        val f = fixture()
        val r = f.report(to = LocalDate(2027, 1, 10)).body<ClinicReport>()
        assertEquals(0, r.patientsRegistered) // the fixture's patient was registered today, not in 2027
        assertEquals(0, r.totalAppointments)
        assertEquals(0, r.consultations)
        assertNull(r.noShowRate)
        assertEquals(7, r.days.size)
        assertEquals(emptyList(), r.professionals)
    }

    @Test
    fun countsPerDayAndPerProfessional() = testApplication {
        val f = fixture()
        f.appointment(f.centro, "a@clinica.com", AppointmentStatus.COMPLETED)
        f.appointment(f.centro, "a@clinica.com", AppointmentStatus.NO_SHOW, hour = 9)
        f.appointment(f.centro, "doc@clinica.com", AppointmentStatus.CANCELLED)
        f.appointment(f.centro, "doc@clinica.com", AppointmentStatus.CONFIRMED, day = LocalDate(2027, 1, 5))
        f.appointment(f.centro, "doc@clinica.com", AppointmentStatus.COMPLETED, day = LocalDate(2027, 1, 6)) // out of range
        val original = f.consultation(f.centro, Instant.parse("2027-01-04T15:00:00Z").toEpochMilli())
        f.consultation(f.centro, Instant.parse("2027-01-04T16:00:00Z").toEpochMilli(), replaces = original) // a correction, not a visit
        val r = f.report(to = LocalDate(2027, 1, 5)).body<ClinicReport>()
        assertEquals(listOf(0, 1, 1, 1), r.days[0].let { listOf(it.scheduled, it.completed, it.cancelled, it.noShow) })
        assertEquals(1, r.days[1].scheduled)
        assertEquals(4, r.totalAppointments)
        assertEquals(1, r.consultations)
        val a = r.professionals.single { it.email == "a@clinica.com" }
        assertEquals(listOf(2, 1, 1), listOf(a.total, a.completed, a.noShow))
        assertEquals(0.5, a.noShowRate)
        val doc = r.professionals.single { it.email == "doc@clinica.com" }
        assertEquals(2, doc.total)
        assertEquals("Dra. Ruiz", doc.name)
    }

    @Test
    fun galapagosConsultationCountsOnItsLocalDay() = testApplication {
        val f = fixture()
        f.consultation(f.island, Instant.parse("2027-01-05T05:30:00Z").toEpochMilli()) // 23:30 of the 4th in Galápagos
        val clinic = f.clinic.copy(role = Role.ADMIN, myStaffType = StaffType.MEDICINA)
        assertEquals(1, ReportService(f.db).report(clinic, monday, monday).consultations)
        assertEquals(0, ReportService(f.db).report(clinic, LocalDate(2027, 1, 5), LocalDate(2027, 1, 5)).consultations)
    }

    @Test
    fun reportCarriesNoPatientIdentifiers() = testApplication {
        val f = fixture(catastrophic = true)
        f.appointment(f.centro, "doc@clinica.com", AppointmentStatus.COMPLETED)
        val from = com.luminesway.infinityclinic.patients.today()
        for (body in listOf(f.report().bodyAsText(), f.admin.get("${f.base}/reports.csv?from=$monday&to=$monday").bodyAsText(), f.report(from = from, to = from).bodyAsText())) {
            assertFalse(doc in body, body)
            assertFalse("Torres" in body || "Luis" in body, body)
        }
        assertEquals(1, f.report(from = from, to = from).body<ClinicReport>().patientsRegistered)
    }

    @Test
    fun badRangeIsRejected() = testApplication {
        val f = fixture()
        val backwards = f.report(from = LocalDate(2027, 1, 5), to = monday)
        assertEquals(HttpStatusCode.BadRequest, backwards.status)
        assertTrue("RANGE_INVALID" in backwards.bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, f.report(to = LocalDate(2028, 2, 8)).status)
        assertEquals(HttpStatusCode.BadRequest, f.admin.get("${f.base}/reports.csv?from=2027-01-05&to=$monday").status)
        assertEquals(HttpStatusCode.BadRequest, f.admin.get("${f.base}/reports?from=nope").status)
    }

    @Test
    fun scopeFollowsRole() = testApplication {
        val f = fixture()
        assertEquals(HttpStatusCode.Forbidden, f.report(f.reception).status)
        assertEquals(HttpStatusCode.Forbidden, f.reception.get("${f.base}/reports.csv?from=$monday&to=$monday").status)
        f.appointment(f.centro, "doc@clinica.com", AppointmentStatus.COMPLETED)
        f.appointment(f.norte, "doc@clinica.com", AppointmentStatus.NO_SHOW)
        f.consultation(f.centro, Instant.parse("2027-01-04T15:00:00Z").toEpochMilli())
        val head = f.report(f.head).body<ClinicReport>()
        assertEquals(f.norte, head.branchId)
        assertEquals(1, head.totalAppointments)
        assertEquals(1, head.days.single().noShow)
        assertNull(head.consultations)
        val admin = f.report().body<ClinicReport>()
        assertNull(admin.branchId)
        assertEquals(2, admin.totalAppointments)
        assertEquals(1, admin.consultations)
    }

    @Test
    fun csvDownloadIsLoggedAsExport() = testApplication {
        val f = fixture()
        val csv = f.admin.get("${f.base}/reports.csv?from=$monday&to=$monday")
        assertEquals(HttpStatusCode.OK, csv.status)
        assertEquals(ContentType.Text.CSV, csv.contentType()?.withoutParameters())
        assertTrue("reporte-$monday-$monday.csv" in csv.headers[HttpHeaders.ContentDisposition].orEmpty())
        val log = f.admin.get("${f.base}/access-log").body<AccessLog>()
        assertTrue(log.entries.any { it.action == AccessAction.EXPORT && it.document == "" && it.email == "doc@clinica.com" })
        f.report() // viewing leaves no line
        assertEquals(1, f.admin.get("${f.base}/access-log").body<AccessLog>().entries.count { it.action == AccessAction.EXPORT })
    }
}
