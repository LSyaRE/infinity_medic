package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.incidents.Incident
import com.luminesway.infinityclinic.incidents.OPERATOR_TOKEN_HEADER
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*

/** R-25: the operator notifies the affected clinics of a breach, and their acknowledgment is kept. */
class IncidentTest {
    private fun ApplicationTestBuilder.client() = createClient { install(ContentNegotiation) { json() } }

    private suspend fun HttpClient.signUp(email: String) = post("/auth/register") {
        contentType(ContentType.Application.Json)
        setBody(Credentials(email, "secreto123"))
    }.body<AuthResponse>().token

    private suspend fun HttpClient.newClinic(token: String, c: Clinic) = post("/clinics") {
        bearerAuth(token); contentType(ContentType.Application.Json); setBody(c)
    }.body<Clinic>()

    private suspend fun HttpClient.report(token: String?, i: Incident) = post("/admin/incidents") {
        token?.let { header(OPERATOR_TOKEN_HEADER, it) }
        contentType(ContentType.Application.Json)
        setBody(i)
    }

    @Test
    fun theAffectedClinicSeesTheNoticeUntilItsAdministratorAcknowledgesIt() = testApplication {
        val db = testDatabase()
        application { module(db, operatorToken = "op-secret") }
        val http = client()
        val ana = http.signUp("ana@clinica.com")
        val luis = http.signUp("luis@clinica.com")
        val worker = http.signUp("worker@clinica.com")
        val norte = http.newClinic(ana, Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        val sur = http.newClinic(luis, Clinic(name = "Sur", branches = listOf(Branch(name = "Matriz", address = "Av. 1"))))
        http.post("/clinics/${norte.id}/members") {
            bearerAuth(ana); contentType(ContentType.Application.Json)
            setBody(Member(email = "worker@clinica.com", role = Role.WORKER, branchId = norte.branches.single().id))
        }
        val notice = Incident(title = "Acceso indebido", body = "Qué pasó, qué datos, desde cuándo…", affectedClinicIds = listOf(norte.id))

        // Only with the operator token: not a user account, not a wrong token.
        assertEquals(HttpStatusCode.Unauthorized, http.report(null, notice).status)
        assertEquals(HttpStatusCode.Unauthorized, http.report(ana, notice).status)
        val created = http.report("op-secret", notice)
        assertEquals(HttpStatusCode.Created, created.status)
        val id = created.body<Incident>().id

        val forNorte = http.get("/clinics/${norte.id}/incidents") { bearerAuth(ana) }.body<List<Incident>>()
        assertEquals("Acceso indebido", forNorte.single().title)
        assertEquals(emptyList(), forNorte.single().affectedClinicIds) // other clinics' ids don't leak
        assertEquals(emptyList(), http.get("/clinics/${sur.id}/incidents") { bearerAuth(luis) }.body<List<Incident>>())
        assertEquals(HttpStatusCode.Forbidden, http.get("/clinics/${norte.id}/incidents") { bearerAuth(worker) }.status)
        // Another clinic can't acknowledge it for itself, nor reach Norte's.
        assertEquals(HttpStatusCode.NotFound, http.post("/clinics/${sur.id}/incidents/$id/ack") { bearerAuth(luis) }.status)
        assertEquals(HttpStatusCode.NotFound, http.post("/clinics/${norte.id}/incidents/$id/ack") { bearerAuth(luis) }.status)

        val ack = http.post("/clinics/${norte.id}/incidents/$id/ack") { bearerAuth(ana) }
        assertEquals(HttpStatusCode.OK, ack.status)
        assertEquals(emptyList(), ack.body<List<Incident>>())
        assertEquals(emptyList(), http.get("/clinics/${norte.id}/incidents") { bearerAuth(ana) }.body<List<Incident>>())
        val kept = transaction(db) { IncidentAcks.selectAll().single() }
        assertEquals(id, kept[IncidentAcks.incidentId])
        assertEquals(norte.id, kept[IncidentAcks.clinicId])
        assertEquals("ana@clinica.com", kept[IncidentAcks.email])
    }

    @Test
    fun withoutAConfiguredTokenTheRouteIsOff() = testApplication {
        application { module(testDatabase(), operatorToken = null) }
        val status = client().report("", Incident(title = "x", body = "y", affectedClinicIds = listOf(1))).status
        assertEquals(HttpStatusCode.NotFound, status)
    }
}
