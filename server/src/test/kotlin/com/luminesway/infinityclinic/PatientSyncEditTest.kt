package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.PatientVersion
import com.luminesway.infinityclinic.patients.SYNC_EDITED_AT_HEADER
import com.luminesway.infinityclinic.patients.SYNC_EDITED_BY_HEADER
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.*

/**
 * A10 (R-11, R-12): a patient edit a sync brings keeps who made it and when, on the server it was made on, marked as
 * synced with the time it arrived; the access log line keeps the caller and the server's clock (R-22).
 */
class PatientSyncEditTest {
    private val ana = PatientSummary(
        firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1),
        sex = Sex.FEMALE, allergies = "Penicilina",
    )

    private class Setup(val doctor: HttpClient, val nurse: HttpClient, val path: String, val clinicId: Long)

    private suspend fun ApplicationTestBuilder.setUp(): Setup {
        application { module(testDatabase()) }
        val doctor = signUp("medico@clinica.com")
        val clinic = doctor.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
        val branch = clinic.branches.single().id
        doctor.postJson("/clinics/${clinic.id}/members", Member("enfermera@clinica.com", Role.WORKER, branch, staffType = StaffType.ENFERMERIA))
        doctor.postJson("/clinics/${clinic.id}/patients", ana.copy(branchId = branch))
        return Setup(doctor, signUp("enfermera@clinica.com"), "/clinics/${clinic.id}/patients/1700000001", clinic.id)
    }

    private suspend fun HttpClient.edit(path: String, patient: PatientSummary, by: String?, at: Long?): HttpResponse = put(path) {
        contentType(ContentType.Application.Json)
        setBody(patient)
        by?.let { header(SYNC_EDITED_BY_HEADER, it) }
        at?.let { header(SYNC_EDITED_AT_HEADER, it.toString()) }
    }

    private suspend fun HttpClient.versions(path: String) = get("$path/versions").body<List<PatientVersion>>()

    @Test
    fun declaredEditIsKeptWithItsTimeAndMarkedSynced() = testApplication {
        val s = setUp()
        val at = System.currentTimeMillis() - 60_000
        val before = System.currentTimeMillis()
        assertEquals(HttpStatusCode.OK, s.doctor.edit(s.path, ana.copy(phone = "0999999999", allergies = "Látex"), "medico@clinica.com", at).status)
        val versions = s.doctor.versions(s.path)
        assertEquals(2, versions.size) // identification and clinical
        for (v in versions) {
            assertEquals("medico@clinica.com", v.replacedBy)
            assertEquals(at, v.replacedAt)
            assertTrue(v.viaSync)
            assertTrue(v.receivedAt!! >= before)
        }
        val now = s.doctor.get(s.path).body<PatientSummary>()
        assertEquals("medico@clinica.com" to at, now.updatedBy to now.updatedAt)
        val update = s.doctor.get("/clinics/${s.clinicId}/access-log").body<AccessLog>().entries.first { it.action == AccessAction.UPDATE }
        assertTrue(update.at >= before) // R-22: the server's clock, never the declared one
    }

    @Test
    fun editAtInTheFutureIs400() = testApplication {
        val s = setUp()
        val response = s.doctor.edit(s.path, ana.copy(phone = "0999999999"), "medico@clinica.com", System.currentTimeMillis() + 3_600_000)
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(emptyList(), s.doctor.versions(s.path))
    }

    @Test
    fun editAtBeforeTheStoredHistoryIs400() = testApplication {
        val s = setUp()
        val start = System.currentTimeMillis()
        s.doctor.edit(s.path, ana.copy(phone = "0999999999"), null, null)
        assertEquals(HttpStatusCode.BadRequest, s.doctor.edit(s.path, ana.copy(phone = "0988888888"), "medico@clinica.com", start - 60_000).status)
        assertEquals(1, s.doctor.versions(s.path).size)
    }

    @Test
    fun someoneElsesNameIs400() = testApplication {
        val s = setUp()
        assertEquals(HttpStatusCode.BadRequest, s.doctor.edit(s.path, ana.copy(phone = "0999999999"), "otra@clinica.com", System.currentTimeMillis()).status)
        assertEquals(HttpStatusCode.BadRequest, s.doctor.edit(s.path, ana.copy(phone = "0999999999"), "medico@clinica.com", null).status) // both or neither
        assertEquals(emptyList(), s.doctor.versions(s.path))
    }

    @Test
    fun aMemberDeclaresOnlyItsOwnEdit() = testApplication {
        val s = setUp()
        val at = System.currentTimeMillis() - 60_000
        assertEquals(HttpStatusCode.BadRequest, s.nurse.edit(s.path, ana.copy(phone = "0999999999"), "medico@clinica.com", at).status)
        assertEquals(emptyList(), s.doctor.versions(s.path))
        assertEquals(HttpStatusCode.OK, s.nurse.edit(s.path, ana.copy(phone = "0999999999"), "enfermera@clinica.com", at).status)
        val v = s.doctor.versions(s.path).single()
        assertEquals(Triple("enfermera@clinica.com", at, true), Triple(v.replacedBy, v.replacedAt, v.viaSync))
    }

    @Test
    fun withoutHeadersNothingChanges() = testApplication {
        val s = setUp()
        s.nurse.edit(s.path, ana.copy(phone = "0999999999"), null, null)
        val v = s.doctor.versions(s.path).single()
        assertEquals(Triple("enfermera@clinica.com", false, null), Triple(v.replacedBy, v.viaSync, v.receivedAt))
        assertEquals("enfermera@clinica.com", s.doctor.get(s.path).body<PatientSummary>().updatedBy)
        // A save that changes nothing doesn't move updatedAt.
        val at = s.doctor.get(s.path).body<PatientSummary>().updatedAt
        s.doctor.edit(s.path, ana.copy(phone = "0999999999"), null, null)
        assertEquals(at, s.doctor.get(s.path).body<PatientSummary>().updatedAt)
    }
}
