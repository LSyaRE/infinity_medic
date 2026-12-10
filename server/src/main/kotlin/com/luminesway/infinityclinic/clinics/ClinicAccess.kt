package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.patients.seesClinical
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.util.*

private val ClinicKey = AttributeKey<Clinic>("clinic")
private val VisibleKey = AttributeKey<List<Long>>("visibleClinics")

/** The clinic of a call inside [clinicScope] (R-21, R-24). Throws outside one: that is a wiring bug, not a 404. */
val ApplicationCall.clinic: Clinic get() = attributes[ClinicKey]

/** Clinic ids whose patients the caller sees: [clinic] itself, or every sharing clinic of its owner (R-03). */
val ApplicationCall.visibleClinics: List<Long> get() = attributes[VisibleKey]

private class ClinicScopeConfig { lateinit var clinics: ClinicService }

private val ClinicScope = createRouteScopedPlugin("ClinicScope", ::ClinicScopeConfig) {
    val clinics = pluginConfig.clinics
    on(AuthenticationChecked) { call ->
        if (call.isHandled) return@on // not signed in: authenticate already answered 401
        val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
            ?: return@on call.respond(HttpStatusCode.NotFound)
        call.attributes.put(ClinicKey, clinic)
        call.attributes.put(VisibleKey, clinics.visibleIds(clinic))
    }
}

private val Clinical = createRouteScopedPlugin("Clinical") {
    on(AuthenticationChecked) { call ->
        if (call.isHandled) return@on // clinicScope answered 404
        if (!call.clinic.seesClinical) call.respond(HttpStatusCode.Forbidden)
    }
}

/** A node that matches without consuming a path segment, so a plugin can cover some routes of a path and not others. */
private class GroupSelector(private val name: String) : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) = RouteSelectorEvaluation.Transparent
    override fun toString() = "($name)"
}

/**
 * R-21, R-24: resolves `/clinics/{id}` once per call for every route built inside; 404 if the caller isn't in that
 * clinic (same as not existing), or it is deleted, or its owner closed the account. Read it with [clinic] and
 * [visibleClinics]. Must sit inside `authenticate`. A future MFA policy in [ClinicService.get] applies here too.
 * Not around `POST /clinics/{id}/restore`: a deleted clinic doesn't resolve.
 */
fun Route.clinicScope(clinics: ClinicService, build: Route.() -> Unit) {
    createChild(GroupSelector("clinic scope")).apply { install(ClinicScope) { this.clinics = clinics }; build() }
}

/**
 * R-21: everything built inside answers 403 to staff outside the health chain, before reading any body. Must sit
 * inside [clinicScope]. Finer rules (prescribes, isAdmin to void, recordsConsents) stay in each route.
 */
fun Route.clinical(build: Route.() -> Unit) {
    createChild(GroupSelector("clinical")).apply { install(Clinical); build() }
}
