package com.luminesway.infinityclinic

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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R-21: the rules by role inside a clinic, which each route keeps (`managesTeam`, `canManage`, owner-only edits).
 * [AuthorizationMatrixTest] covers outsiders and staff outside the health chain; this covers heads, workers and
 * someone removed whose token is still valid.
 */
class ClinicAuthorizationTest {
    private class Team(val admin: HttpClient, val head: HttpClient, val worker: HttpClient, val clinic: Clinic, val centro: Long, val sur: Long) {
        val id get() = clinic.id
    }

    private suspend fun ApplicationTestBuilder.clinicWithTeam(): Team {
        val admin = signUp("admin@c.com")
        val clinic = admin.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"), Branch(name = "Sur", address = "Av. 2")))).body<Clinic>()
        val (centro, sur) = clinic.branches.map { it.id }
        for ((email, role) in listOf("jefe@c.com" to Role.BRANCH_HEAD, "trabajador@c.com" to Role.WORKER)) {
            assertEquals(HttpStatusCode.Created, admin.postJson("/clinics/${clinic.id}/members", Member(email, role, centro, staffType = StaffType.MEDICINA)).status)
        }
        return Team(admin, signUp("jefe@c.com"), signUp("trabajador@c.com"), clinic, centro, sur)
    }

    @Test
    fun nonOwnerCannotUpdateDeleteOrRestoreClinic() = testApplication {
        application { module(testDatabase()) }
        val t = clinicWithTeam()
        for (who in listOf(t.head, t.worker)) {
            assertEquals(HttpStatusCode.NotFound, who.putJson("/clinics/${t.id}", t.clinic.copy(name = "Hack")).status)
            assertEquals(HttpStatusCode.NotFound, who.delete("/clinics/${t.id}").status)
        }
        assertEquals("Norte", t.admin.get("/clinics").body<List<Clinic>>().single().name)
        // Restore only means something on a deleted clinic: the team can't bring it back.
        assertEquals(HttpStatusCode.OK, t.admin.delete("/clinics/${t.id}").status)
        for (who in listOf(t.head, t.worker)) assertEquals(HttpStatusCode.NotFound, who.post("/clinics/${t.id}/restore").status)
        assertEquals(emptyList(), t.admin.get("/clinics").body<List<Clinic>>())
    }

    @Test
    fun branchHeadCannotManageAnotherBranch() = testApplication {
        application { module(testDatabase()) }
        val t = clinicWithTeam()
        val members = "/clinics/${t.id}/members"
        for (m in listOf(Member("x@c.com", Role.WORKER, t.sur), Member("y@c.com", Role.BRANCH_HEAD, t.centro))) {
            val res = t.head.postJson(members, m)
            assertEquals(HttpStatusCode.Forbidden, res.status)
            assertEquals(listOf("NOT_ALLOWED"), res.body<List<String>>())
        }
        assertEquals(HttpStatusCode.Created, t.admin.postJson(members, Member("otro@c.com", Role.WORKER, t.sur)).status)
        assertEquals(HttpStatusCode.NotFound, t.head.putJson("$members/otro@c.com", Member("otro@c.com", Role.WORKER, t.centro)).status)
        assertEquals(HttpStatusCode.NotFound, t.head.delete("$members/otro@c.com").status)
        val seen = t.head.get(members).body<List<Member>>()
        assertTrue(seen.isNotEmpty() && seen.none { it.branchId == t.sur }, "$seen")
        assertEquals(t.sur, t.admin.get(members).body<List<Member>>().single { it.email == "otro@c.com" }.branchId)
    }

    @Test
    fun workerCannotSeeOrManageTeam() = testApplication {
        application { module(testDatabase()) }
        val t = clinicWithTeam()
        assertEquals(HttpStatusCode.Forbidden, t.worker.get("/clinics/${t.id}/members").status)
        val res = t.worker.postJson("/clinics/${t.id}/members", Member("x@c.com", Role.WORKER, t.centro))
        assertEquals(HttpStatusCode.Forbidden, res.status)
        assertEquals(listOf("NOT_ALLOWED"), res.body<List<String>>())
    }

    @Test
    fun removedMemberLosesAccess() = testApplication {
        application { module(testDatabase()) }
        val t = clinicWithTeam()
        val doc = "1700000001"
        val patient = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = doc, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = t.centro)
        assertEquals(HttpStatusCode.Created, t.admin.postJson("/clinics/${t.id}/patients", patient).status)
        assertEquals(HttpStatusCode.OK, t.worker.get("/clinics/${t.id}/patients").status)
        assertEquals(HttpStatusCode.OK, t.admin.delete("/clinics/${t.id}/members/trabajador@c.com").status)
        // Same client, same still-valid token.
        assertEquals(HttpStatusCode.NotFound, t.worker.get("/clinics/${t.id}/patients").status)
        assertEquals(HttpStatusCode.NotFound, t.worker.get("/clinics/${t.id}/patients/$doc/consultations").status)
        assertEquals(emptyList(), t.worker.get("/clinics").body<List<Clinic>>())
    }
}
