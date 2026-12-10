package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.*

/**
 * F1 T5 (R-08, R-21, R-22): the patient list is a list view (no clinical data, no catastrophic names) with one LIST
 * line per call; `?full=1` is for sync, limited to what each role syncs, with at most one SYNC_PULL a day.
 */
class PatientListTest {
    /** Clinic "Norte" with branches Matriz and Sur, and its team; patient 1700000001 is catastrophic, in Matriz. */
    private class Team(val clinicId: Long, val doctor: HttpClient, val nurse: HttpClient, val south: HttpClient, val desk: HttpClient) {
        val url = "/clinics/$clinicId/patients"
    }

    private suspend fun ApplicationTestBuilder.team(): Team {
        val doctor = signUp("doc@clinica.com")
        val clinic = doctor.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).body<Clinic>()
        val (matriz, sur) = clinic.branches.map { it.id }
        for ((email, branch, type) in listOf(
            Triple("enfermera@clinica.com", matriz, StaffType.ENFERMERIA),
            Triple("sur@clinica.com", sur, StaffType.ENFERMERIA),
            Triple("recepcion@clinica.com", matriz, StaffType.RECEPCION),
        )) doctor.postJson("/clinics/${clinic.id}/members", Member(email, Role.WORKER, branch, staffType = type))
        val torres = PatientSummary(
            firstSurname = "Torres", firstName = "Luis", document = "1700000001", birthDate = LocalDate(1990, 1, 1),
            sex = Sex.MALE, branchId = matriz, allergies = "Penicilina",
        )
        doctor.postJson("/clinics/${clinic.id}/patients", torres)
        doctor.putJson("/clinics/${clinic.id}/patients/1700000001", torres.copy(catastrophic = true))
        return Team(clinic.id, doctor, signUp("enfermera@clinica.com"), signUp("sur@clinica.com"), signUp("recepcion@clinica.com"))
    }

    private suspend fun HttpClient.patients(url: String) = get(url).body<List<PatientSummary>>()
    private suspend fun Team.log() = doctor.get("/clinics/$clinicId/access-log").body<AccessLog>()

    @Test
    fun listNeverCarriesCatastrophicNamesOrClinicalData() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        for (client in listOf(t.nurse, t.doctor)) {
            val torres = client.patients(t.url).single()
            assertEquals("", torres.firstSurname)
            assertNull(torres.allergies)
            assertTrue(torres.catastrophic)
            assertEquals("1700000001", torres.displayLabel)
        }
    }

    @Test
    fun eachListCallLeavesOneListLine() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        repeat(2) { t.nurse.get(t.url) }
        val lines = t.log().entries.filter { it.action == AccessAction.LIST }
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.document == "" && it.email == "enfermera@clinica.com" && it.clinicId == t.clinicId })
    }

    @Test
    fun adminFullListKeepsNamesAndIsLogged() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        repeat(2) {
            val torres = t.doctor.patients("${t.url}?full=1").single()
            assertEquals("Torres", torres.firstSurname)
            assertEquals("Penicilina", torres.allergies)
        }
        val pulls = t.log().entries.filter { it.action == AccessAction.SYNC_PULL }
        assertEquals(1, pulls.size) // one a day
        assertEquals("", pulls.single().document)
        assertEquals("doc@clinica.com", pulls.single().email)
        assertTrue(t.log().entries.none { it.action == AccessAction.LIST })
    }

    @Test
    fun memberFullListIsItsBranchOnly() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val mine = t.nurse.patients("${t.url}?full=1").single()
        assertEquals("Torres", mine.firstSurname)
        assertEquals("Penicilina", mine.allergies)
        assertTrue(t.south.patients("${t.url}?full=1").isEmpty())
        // Its plain list keeps today's scope (the whole clinic), in list view.
        assertEquals("", t.south.patients(t.url).single().firstSurname)
    }

    @Test
    fun receptionFullListHasNoClinicalData() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val torres = t.desk.patients("${t.url}?full=1").single()
        assertEquals("Torres", torres.firstSurname)
        assertNull(torres.allergies)
        assertTrue(torres.catastrophic)
        assertEquals(1, t.log().entries.count { it.action == AccessAction.SYNC_PULL && it.email == "recepcion@clinica.com" })
    }

    /** An administrator's clinic with these patients, created in this order. Returns its client and the clinic id. */
    private suspend fun ApplicationTestBuilder.clinicWithPatients(vararg documents: String): Pair<HttpClient, Long> {
        val doc = signUp("doc@clinica.com")
        val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1")))).body<Clinic>()
        for (d in documents) doc.postJson(
            "/clinics/${clinic.id}/patients",
            PatientSummary(firstSurname = "Torres", firstName = "Luis", document = d, birthDate = LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = clinic.branches.single().id),
        )
        return doc to clinic.id
    }

    /** A05: optional paging; without `limit` the list is whole, as the app pages and searches it itself. */
    @Test
    fun limitAndOffsetPageTheList() = testApplication {
        application { module(testDatabase()) }
        val (doc, clinicId) = clinicWithPatients("1700000001", "1700000002", "1700000003")
        suspend fun documents(query: String) = doc.get("/clinics/$clinicId/patients$query").body<List<PatientSummary>>().map { it.document }
        assertEquals(listOf("1700000003", "1700000002"), documents("?limit=2")) // newest first, as today
        assertEquals(listOf("1700000001"), documents("?offset=2&limit=2"))
        assertEquals(listOf("1700000003"), documents("?full=1&limit=1"))
        assertEquals(3, documents("").size) // no limit: all, as the app expects
        for (bad in listOf("?limit=0", "?limit=1001", "?limit=x", "?offset=-1&limit=2", "?offset=x")) {
            assertEquals(HttpStatusCode.BadRequest, doc.get("/clinics/$clinicId/patients$bad").status, bad)
        }
        // Each page is a list call of its own (R-22); a refused one isn't.
        assertEquals(3, doc.get("/clinics/$clinicId/access-log").body<AccessLog>().entries.count { it.action == AccessAction.LIST })
    }

    @Test
    fun existingLogStillVerifiesAfterNewActions() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        t.nurse.get(t.url)
        t.nurse.get("${t.url}?full=1")
        t.nurse.get("${t.url}/1700000001")
        assertTrue(t.log().intact)
    }
}
