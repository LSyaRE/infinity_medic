package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.MFA_REQUIRED
import com.luminesway.infinityclinic.auth.UserResponse
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F4, R-24, D4: the central server asks the health chain and administrators for a second factor, per clinic. */
class MfaPolicyTest {
    private suspend fun createClinic(client: HttpClient, name: String, type: StaffType = StaffType.MEDICINA) =
        client.postJson("/clinics", Clinic(name = name, branches = listOf(Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA)), myStaffType = type)).body<Clinic>()

    @Test fun clinicalStaffWithoutMfaGet403UntilEnrolled() = testApplication {
        application { module(testDatabase(), requireMfa = true) }
        val doc = signUp("doc@clinica.com")
        val clinic = createClinic(doc, "Norte")
        assertTrue(doc.get("/clinics").body<List<Clinic>>().single().mfaSetupRequired)
        val blocked = doc.get("/clinics/${clinic.id}/patients")
        assertEquals(HttpStatusCode.Forbidden, blocked.status) // StatusPages maps it before Throwable → 500
        assertEquals(MFA_REQUIRED, blocked.bodyAsText().trim('"'))
        enrollMfa(doc)
        assertFalse(doc.get("/clinics").body<List<Clinic>>().single().mfaSetupRequired)
        assertEquals(HttpStatusCode.OK, doc.get("/clinics/${clinic.id}/patients").status)
    }

    @Test fun anAdminWithoutMfaCannotEditOrDeleteTheClinic() = testApplication {
        application { module(testDatabase(), requireMfa = true) }
        val doc = signUp("doc@clinica.com")
        val clinic = createClinic(doc, "Norte", StaffType.ADMINISTRACION)
        assertEquals(HttpStatusCode.Forbidden, doc.putJson("/clinics/${clinic.id}", clinic.copy(name = "Otro")).status)
        assertEquals(HttpStatusCode.Forbidden, doc.delete("/clinics/${clinic.id}").status)
        assertEquals("Norte", doc.get("/clinics").body<List<Clinic>>().single().name)
    }

    @Test fun policyIsPerClinic() = testApplication {
        application { module(testDatabase(), requireMfa = true) }
        // recepcion@ is RECEPCION in clinic A and owns clinic B (admin there).
        val owner = signUp("doc@clinica.com")
        enrollMfa(owner)
        val a = createClinic(owner, "A")
        owner.postJson("/clinics/${a.id}/members", Member("recepcion@clinica.com", Role.WORKER, a.branches.single().id, staffType = StaffType.RECEPCION))
        val rec = signUp("recepcion@clinica.com")
        val b = createClinic(rec, "B", StaffType.RECEPCION)
        assertEquals(HttpStatusCode.OK, rec.get("/clinics/${a.id}/patients").status)
        assertEquals(HttpStatusCode.Forbidden, rec.get("/clinics/${b.id}/patients").status)
    }

    @Test fun withoutTheFlagNothingChanges() = testApplication {
        application { module(testDatabase()) }
        val doc = signUp("doc@clinica.com")
        val clinic = createClinic(doc, "Norte")
        assertFalse(doc.get("/clinics").body<List<Clinic>>().single().mfaSetupRequired)
        assertEquals(HttpStatusCode.OK, doc.get("/clinics/${clinic.id}/patients").status)
    }

    @Test fun operatorResetsALostSecondFactor() = testApplication {
        application { module(testDatabase(), operatorToken = "op", requireMfa = true) }
        val (ana, _) = signUpWithMfa("ana@clinica.com")
        suspend fun reset(token: String) = jsonClient().post("/admin/mfa-reset") {
            header("X-Operator-Token", token); contentType(ContentType.Application.Json); setBody(UserResponse("ana@clinica.com"))
        }
        assertEquals(HttpStatusCode.Unauthorized, reset("wrong").status)
        assertEquals(HttpStatusCode.NoContent, reset("op").status)
        assertEquals(HttpStatusCode.Unauthorized, ana.get("/auth/me").status)
        assertNull(jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).body<AuthResponse>().mfaChallenge)
    }
}
