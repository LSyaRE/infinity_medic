package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.SYNC_CREATED_AT_HEADER
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.SYNC_COPY_HEADER
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.*
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * F1 T6 (R-06, R-11, R-22): a sync header is honoured for whoever may do the action it comes with, members included
 * (they sync too), and never grants or removes a permission. Characterization: pins what the routes already do, so
 * nobody "fixes" them into administrator-only and cuts a member's sync.
 */
class SyncHeadersTest {
    /** Clinic "Norte" (Matriz, Sur); doctor = administrator, nurse = nursing and desk = reception, both in Matriz. */
    private class Team(val clinic: Clinic, val doctor: HttpClient, val nurse: HttpClient, val desk: HttpClient) {
        val matriz get() = clinic.branches.single { it.name == "Matriz" }.id
        val sur get() = clinic.branches.single { it.name == "Sur" }.id
        val patients = "/clinics/${clinic.id}/patients"
        val consultations = "$patients/1700000001/consultations"
    }

    private suspend fun ApplicationTestBuilder.team(): Team {
        val doctor = signUp("doc@clinica.com")
        val clinic = doctor.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Matriz", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).body<Clinic>()
        val matriz = clinic.branches.single { it.name == "Matriz" }.id
        doctor.postJson("/clinics/${clinic.id}/members", Member("enfermera@clinica.com", Role.WORKER, matriz, staffType = StaffType.ENFERMERIA))
        doctor.postJson("/clinics/${clinic.id}/members", Member("recepcion@clinica.com", Role.WORKER, matriz, staffType = StaffType.RECEPCION))
        doctor.postJson("/clinics/${clinic.id}/patients", PatientSummary("Torres", "Luis", "1700000001", LocalDate(1990, 1, 1), sex = Sex.MALE, branchId = matriz))
        return Team(clinic, doctor, signUp("enfermera@clinica.com"), signUp("recepcion@clinica.com"))
    }

    private suspend fun HttpClient.consult(url: String, author: String, at: Long): HttpResponse = post(url) {
        contentType(ContentType.Application.Json)
        header(SYNC_CREATED_AT_HEADER, at.toString())
        setBody(Consultation(reason = "Control", authorEmail = author))
    }

    /** A minor (R-06) with no representative: what a copy from before R-06 looks like. */
    private fun minor(branch: Long) = PatientSummary("Paz", "Lía", "1700000002", LocalDate(2020, 1, 1), sex = Sex.FEMALE, branchId = branch)

    private suspend fun HttpClient.copy(url: String, patient: PatientSummary, syncCopy: Boolean = true): HttpResponse = post(url) {
        contentType(ContentType.Application.Json)
        if (syncCopy) header(SYNC_COPY_HEADER, "1")
        setBody(patient)
    }

    @Test
    fun memberSyncsItsOwnConsultationWithItsTime() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val declared = System.currentTimeMillis() - 3.days.inWholeMilliseconds
        val before = System.currentTimeMillis()
        val response = t.nurse.consult(t.consultations, "enfermera@clinica.com", declared)
        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals(declared, response.body<Consultation>().createdAt)
        val create = t.doctor.get("/clinics/${t.clinic.id}/access-log").body<AccessLog>().entries
            .first { it.action == AccessAction.CREATE && it.email == "enfermera@clinica.com" }
        assertTrue(create.at >= before, "the log keeps the server's time, not the declared one")
    }

    @Test
    fun nobodyDeclaresSomeoneElsesRecord() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        assertEquals(HttpStatusCode.BadRequest, t.nurse.consult(t.consultations, "doc@clinica.com", System.currentTimeMillis() - 1.days.inWholeMilliseconds).status)
    }

    @Test
    fun aFutureTimeIs400() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        assertEquals(HttpStatusCode.BadRequest, t.nurse.consult(t.consultations, "enfermera@clinica.com", System.currentTimeMillis() + 1.hours.inWholeMilliseconds).status)
        // Within the clock skew it's still the caller's own record, now.
        assertEquals(HttpStatusCode.Created, t.nurse.consult(t.consultations, "enfermera@clinica.com", System.currentTimeMillis() + 1.minutes.inWholeMilliseconds).status)
    }

    @Test
    fun receptionCannotUseTheHeaderToWriteClinical() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        assertEquals(HttpStatusCode.Forbidden, t.desk.consult(t.consultations, "recepcion@clinica.com", System.currentTimeMillis() - 1.days.inWholeMilliseconds).status)
    }

    @Test
    fun memberCopiesAPreR06MinorIntoItsBranch() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val response = t.desk.copy(t.patients, minor(t.sur))
        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals(t.matriz, response.body<PatientSummary>().branchId) // its own branch, whatever it sent
    }

    @Test
    fun withoutTheHeaderAMinorNeedsItsRepresentative() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val response = t.desk.copy(t.patients, minor(t.matriz), syncCopy = false)
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("REPRESENTATIVE_REQUIRED" in response.body<List<String>>())
    }

    @Test
    fun aCopyStillChecksTheRepresentativeDocument() = testApplication {
        application { module(testDatabase()) }
        val t = team()
        val response = t.desk.copy(t.patients, minor(t.matriz).copy(representativeDocument = "123"))
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("REPRESENTATIVE_DOCUMENT_INVALID" in response.body<List<String>>())
    }
}
