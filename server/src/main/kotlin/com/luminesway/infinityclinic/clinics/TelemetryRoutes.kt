package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.NodeStatus
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.sync.NodeTelemetry
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.validate
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlinx.serialization.json.Json

/**
 * A12, R-25, R-26: desktops report their health after each sync (`POST /clinics/{id}/telemetry`, 204) and the clinic's
 * administrators list it (`GET /clinics/{id}/nodes`). Administrators only; anyone else gets 404, like other clinic
 * routes. The body must be exactly a [NodeTelemetry] (unknown keys are refused, R-46) and [validate]; errors come back
 * as 400 with their names. Not logged in the access log: no patient record is involved.
 */
fun Route.telemetryRoutes(db: Database, clinics: ClinicService) {
    authenticate(AUTH_BEARER) {
        route("/clinics/{id}") {
            val adminClinic = { call: io.ktor.server.application.ApplicationCall ->
                call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }?.takeIf { it.isAdmin }
            }
            post("/telemetry") {
                val clinic = adminClinic(call) ?: return@post call.respond(HttpStatusCode.NotFound)
                // Json, not WireJson: an unknown key could carry free text, so it is refused (R-46).
                val report = runCatching { Json.decodeFromString<NodeTelemetry>(call.receiveText()) }
                    .getOrElse { return@post call.respond(HttpStatusCode.BadRequest) }
                val errors = report.validate()
                if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
                transaction(db) {
                    NodeStatus.upsert {
                        it[nodeId] = report.nodeId
                        it[clinicId] = clinic.id
                        it[updatedAt] = System.currentTimeMillis()
                        it[appVersion] = report.appVersion
                        it[lastSyncOkAt] = report.lastSyncOkAt
                        it[lastSyncError] = report.lastSyncError?.name
                        it[openConflicts] = report.openConflicts
                        it[backupLastOkAt] = report.backupLastOkAt
                        it[localLogIntact] = report.localLogIntact
                    }
                }
                call.respond(HttpStatusCode.NoContent)
            }
            get("/nodes") {
                val clinic = adminClinic(call) ?: return@get call.respond(HttpStatusCode.NotFound)
                call.respond(transaction(db) {
                    NodeStatus.selectAll().where { NodeStatus.clinicId eq clinic.id }.orderBy(NodeStatus.nodeId).map {
                        NodeTelemetry(
                            it[NodeStatus.nodeId], it[NodeStatus.appVersion], it[NodeStatus.lastSyncOkAt],
                            it[NodeStatus.lastSyncError]?.let { e -> SyncError.entries.firstOrNull { s -> s.name == e } },
                            it[NodeStatus.openConflicts], it[NodeStatus.backupLastOkAt], it[NodeStatus.localLogIntact],
                        )
                    }
                })
            }
        }
    }
}
