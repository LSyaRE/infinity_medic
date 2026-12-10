package com.luminesway.infinityclinic

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*

/**
 * A06, R-12: answers 426 Upgrade Required, with `{"minVersion": …}`, to any call whose [CLIENT_VERSION_HEADER] is
 * missing or below [minVersion], so an outdated desktop stops writing the old model. Exempt: `/`, paths under
 * `/health`, `/metrics` (Prometheus, A12) and `/admin/` (operator, X-Operator-Token) and CORS preflights (OPTIONS carries no custom header).
 * Installed by [main] and [startLocalServer], not by [module], so tests that call module() stay unversioned.
 */
fun Application.requireClientVersion(minVersion: String = MIN_CLIENT_VERSION) {
    install(createApplicationPlugin("ClientVersion") {
        onCall { call ->
            val path = call.request.path()
            val exempt = call.request.httpMethod == HttpMethod.Options || path == "/" || path == "/metrics" ||
                path.startsWith("/health") || path.startsWith("/admin/")
            val version = call.request.headers[CLIENT_VERSION_HEADER]
            if (!exempt && (version == null || !isAtLeast(version, minVersion))) {
                call.respond(HttpStatusCode.UpgradeRequired, mapOf("minVersion" to minVersion))
            }
        }
    })
}
