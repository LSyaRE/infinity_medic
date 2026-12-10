package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.MFA_REQUIRED

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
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
import io.ktor.server.application.plugin
import io.ktor.server.routing.HttpMethodRouteSelector
import io.ktor.server.routing.PathSegmentConstantRouteSelector
import io.ktor.server.routing.PathSegmentParameterRouteSelector
import io.ktor.server.routing.RoutingNode
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** R-21, R-24: every clinical route refuses staff outside the health chain; every clinic route hides from outsiders. */
class AuthorizationMatrixTest {
    /** Identification routes under /patients/{document}: any staff type, clinical fields hidden by shown(). */
    private val identification = setOf(
        "GET /clinics/{id}/patients/{document}", "PUT /clinics/{id}/patients/{document}",
        "DELETE /clinics/{id}/patients/{document}", "POST /clinics/{id}/patients/{document}/reveal-name",
        "POST /clinics/{id}/patients/{document}/erase-contact", "GET /clinics/{id}/patients/{document}/versions",
        "POST /clinics/{id}/patients/{document}/restore",
    )

    private fun RoutingNode.endpoints(path: String = ""): List<Pair<HttpMethod, String>> {
        val here = when (val s = selector) {
            is PathSegmentConstantRouteSelector -> "$path/${s.value}"
            is PathSegmentParameterRouteSelector -> "$path/{${s.name}}"
            else -> path
        }
        val mine = (selector as? HttpMethodRouteSelector)?.let { listOf(it.method to here) }.orEmpty()
        return mine + children.flatMap { it.endpoints(here) }
    }

    private suspend fun HttpClient.send(method: HttpMethod, path: String, body: Any? = null) = request(path) {
        this.method = method
        if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
    }

    @Test
    fun clinicalRoutesRefuseStaffOutsideTheHealthChainAndClinicRoutesHideFromOutsiders() = testApplication {
        lateinit var root: RoutingNode
        application { module(testDatabase()); root = plugin(RoutingRoot) }
        val branch = Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA)
        // The administrator is ADMINISTRACION: an admin without clinical access (R-21).
        val admin = signUp("admin@clinica.com")
        val clinic = admin.send(HttpMethod.Post, "/clinics", Clinic(name = "Norte", branches = listOf(branch), myStaffType = StaffType.ADMINISTRACION)).body<Clinic>()
        val centro = clinic.branches.single().id
        for ((email, type) in listOf("recepcion@clinica.com" to StaffType.RECEPCION, "medico@clinica.com" to StaffType.MEDICINA)) {
            assertEquals(HttpStatusCode.Created, admin.send(HttpMethod.Post, "/clinics/${clinic.id}/members", Member(email, Role.WORKER, centro, staffType = type)).status)
        }
        val reception = signUp("recepcion@clinica.com")
        val doctor = signUp("medico@clinica.com")
        val outsider = signUp("otro@clinica.com")
        outsider.send(HttpMethod.Post, "/clinics", Clinic(name = "Sur", branches = listOf(branch)))
        val document = "1700000001"
        val made = admin.send(HttpMethod.Post, "/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Ana", document = document, birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = centro))
        assertEquals(HttpStatusCode.Created, made.status, made.bodyAsText())

        fun concrete(path: String) = path.replace("{id}", "${clinic.id}").replace("{document}", document).replace(Regex("\\{[^}]+}"), "1")
        val all = root.endpoints()
        val patientPrefix = "/clinics/{id}/patients/{document}"
        val clinical = all.filter { (m, p) -> p.startsWith(patientPrefix) && "${m.value} $p" !in identification }
        assertTrue(clinical.size >= 20, "route walk found only $clinical") // consultations 2, prescriptions 3, certificates 3, consents 5, exam orders 5, pdf, export
        for ((method, path) in clinical) for ((who, api) in listOf("ADMINISTRACION admin" to admin, "RECEPCION" to reception)) {
            assertEquals(HttpStatusCode.Forbidden, api.send(method, concrete(path)).status, "$who → ${method.value} $path")
        }
        for ((method, path) in all.filter { it.second.startsWith("/clinics/{id}") }) {
            assertEquals(HttpStatusCode.NotFound, outsider.send(method, concrete(path)).status, "outsider → ${method.value} $path")
        }
        // Control: the health chain does get through, so the test can't pass by refusing everything.
        assertEquals(HttpStatusCode.OK, doctor.send(HttpMethod.Get, "/clinics/${clinic.id}/patients/$document/consultations").status)
        // F8: the agenda is administrative (R-21: its note isn't clinical), so reception works with it.
        assertTrue(all.any { it.second == "/clinics/{id}/appointments" }, "agenda routes are mounted")
        assertEquals(HttpStatusCode.OK, reception.send(HttpMethod.Get, "/clinics/${clinic.id}/schedules").status)
        assertEquals(HttpStatusCode.OK, reception.send(HttpMethod.Get, "/clinics/${clinic.id}/appointments?document=$document").status)
        // F10: reports are for the administrator and branch heads (R-21): a worker, even reception, gets 403.
        for (path in listOf("/clinics/{id}/reports", "/clinics/{id}/reports.csv")) {
            assertTrue(all.any { it == HttpMethod.Get to path }, "$path is mounted")
            assertEquals(HttpStatusCode.Forbidden, reception.send(HttpMethod.Get, concrete(path) + "?from=2027-01-04&to=2027-01-04").status, path)
            assertEquals(HttpStatusCode.Forbidden, doctor.send(HttpMethod.Get, concrete(path) + "?from=2027-01-04&to=2027-01-04").status, path)
            assertEquals(HttpStatusCode.OK, admin.send(HttpMethod.Get, concrete(path) + "?from=2027-01-04&to=2027-01-04").status, path)
        }
    }

    /** F4, R-24, D4: on the central server, every `/clinics/{id}/…` route refuses an administrator without MFA. */
    @Test
    fun everyClinicRouteAsksForTheSecondFactor() = testApplication {
        lateinit var root: RoutingNode
        application { module(testDatabase(), requireMfa = true); root = plugin(RoutingRoot) }
        val admin = signUp("admin@clinica.com")
        val clinic = admin.send(HttpMethod.Post, "/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1", province = Province.PICHINCHA)))).body<Clinic>()
        val routes = root.endpoints().filter { it.second.startsWith("/clinics/{id}") && it.second != "/clinics/{id}/restore" } // a deleted clinic doesn't resolve
        assertTrue(routes.size >= 30, "route walk found only $routes")
        for ((method, path) in routes) {
            val answer = admin.send(method, path.replace("{id}", "${clinic.id}").replace(Regex("\\{[^}]+}"), "1"))
            assertEquals(HttpStatusCode.Forbidden, answer.status, "${method.value} $path")
            assertEquals(MFA_REQUIRED, answer.bodyAsText().trim('"'), "${method.value} $path")
        }
    }
}
