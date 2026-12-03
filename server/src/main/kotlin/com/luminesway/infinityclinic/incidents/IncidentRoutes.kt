package com.luminesway.infinityclinic.incidents

import com.luminesway.infinityclinic.IncidentAcks
import com.luminesway.infinityclinic.Incidents
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.owner
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.security.MessageDigest

/** R-25: breach notices to clinics and their acknowledgments. See docs/operacion/incidentes.md. */
class IncidentService(private val db: Database) {

    fun create(i: Incident): Incident = transaction(db) {
        val now = System.currentTimeMillis()
        val id = Incidents.insert {
            it[createdAt] = now
            it[title] = i.title
            it[body] = i.body
            it[affectedClinicIds] = i.affectedClinicIds.joinToString(",")
        }[Incidents.id]
        i.copy(id = id, createdAt = now)
    }

    /** The notices that affect [clinicId] and nobody in it has acknowledged yet, oldest first, without the clinic list. */
    fun pending(clinicId: Long): List<Incident> = transaction(db) {
        val acked = IncidentAcks.selectAll().where { IncidentAcks.clinicId eq clinicId }.mapTo(HashSet()) { it[IncidentAcks.incidentId] }
        Incidents.selectAll().orderBy(Incidents.createdAt, SortOrder.ASC)
            .filter { it[Incidents.id] !in acked && clinicId in it.clinicIds() }
            .map { Incident(it[Incidents.id], it[Incidents.createdAt], it[Incidents.title], it[Incidents.body]) }
    }

    /** Records that [email] saw [incidentId] for [clinicId]. False if it doesn't affect that clinic; the first ack stays. */
    fun acknowledge(incidentId: Long, clinicId: Long, email: String): Boolean = transaction(db) {
        val row = Incidents.selectAll().where { Incidents.id eq incidentId }.singleOrNull()
        if (row == null || clinicId !in row.clinicIds()) return@transaction false
        IncidentAcks.insertIgnore {
            it[IncidentAcks.incidentId] = incidentId
            it[IncidentAcks.clinicId] = clinicId
            it[IncidentAcks.email] = email
            it[at] = System.currentTimeMillis()
        }
        true
    }

    private fun ResultRow.clinicIds() = this[Incidents.affectedClinicIds].split(",").mapNotNull { it.toLongOrNull() }
}

/** Header that carries the operator token on `POST /admin/incidents`. */
const val OPERATOR_TOKEN_HEADER = "X-Operator-Token"

/**
 * `POST /admin/incidents`: the operator (not a user account) creates a notice, with [operatorToken] (from the
 * OPERATOR_TOKEN env var) in [OPERATOR_TOKEN_HEADER]; without a configured token the route answers 404.
 * `GET /clinics/{id}/incidents` and `POST /clinics/{id}/incidents/{incidentId}/ack` (both answer the pending list):
 * only the clinic's administrator.
 */
fun Route.incidentRoutes(service: IncidentService, clinics: ClinicService, operatorToken: String?) {
    post("/admin/incidents") {
        val expected = operatorToken?.takeIf { it.isNotBlank() } ?: return@post call.respond(HttpStatusCode.NotFound)
        val sent = call.request.headers[OPERATOR_TOKEN_HEADER].orEmpty()
        if (!MessageDigest.isEqual(sent.toByteArray(), expected.toByteArray())) return@post call.respond(HttpStatusCode.Unauthorized)
        val incident = call.receive<Incident>().let { it.copy(title = it.title.trim(), body = it.body.trim(), affectedClinicIds = it.affectedClinicIds.distinct()) }
        if (incident.title.isEmpty() || incident.body.isEmpty() || incident.affectedClinicIds.isEmpty()) {
            return@post call.respond(HttpStatusCode.BadRequest)
        }
        call.respond(HttpStatusCode.Created, service.create(incident))
    }
    authenticate(AUTH_BEARER) {
        route("/clinics/{id}/incidents") {
            get {
                val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
                    ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!clinic.isAdmin) return@get call.respond(HttpStatusCode.Forbidden)
                call.respond(service.pending(clinic.id))
            }
            post("/{incidentId}/ack") {
                val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
                    ?: return@post call.respond(HttpStatusCode.NotFound)
                if (!clinic.isAdmin) return@post call.respond(HttpStatusCode.Forbidden)
                val incidentId = call.parameters["incidentId"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
                if (!service.acknowledge(incidentId, clinic.id, call.owner)) return@post call.respond(HttpStatusCode.NotFound)
                call.respond(service.pending(clinic.id)) // what is still pending, so the app needs no second call
            }
        }
    }
}
