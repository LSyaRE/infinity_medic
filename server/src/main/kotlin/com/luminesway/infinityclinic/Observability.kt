package com.luminesway.infinityclinic

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.metrics.micrometer.*
import io.ktor.server.routing.*
import io.micrometer.core.instrument.Metrics
import io.micrometer.core.instrument.config.MeterFilter
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.security.MessageDigest
import io.ktor.server.plugins.*
import io.ktor.server.plugins.bodylimit.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.event.Level
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val IDENTIFYING_PARENTS = setOf("patients", "members")

/**
 * F1, R-23: the largest request body the server reads; bigger ones get 413 before being read. Leaves room for a
 * consent scan ([com.luminesway.infinityclinic.consultations.MAX_CONSENT_ATTACHMENT_BYTES]) in Base64 plus its JSON.
 */
const val MAX_REQUEST_BYTES = 8L * 1024 * 1024

/**
 * R-23, R-46: patient documents and member e-mails travel in the path; the log only ever sees `*`. Segments in
 * [keep] stay as they are (route placeholders, see [metricRoute]).
 */
internal fun redactedPath(path: String, keep: Set<String> = emptySet()): String {
    val segments = path.split('/')
    return segments.mapIndexed { i, segment ->
        if (i > 0 && segments[i - 1] in IDENTIFYING_PARENTS && segment !in keep) "*" else segment
    }.joinToString("/")
}

/** Same type and stack trace, no message: messages of SQL and JSON errors carry patient data (R-23, R-46). */
internal class RedactedException(type: String, cause: Throwable?) : RuntimeException(type, cause, false, true)

internal fun Throwable.redacted(depth: Int = 0): Throwable =
    RedactedException(javaClass.name, cause?.takeIf { depth < 8 }?.redacted(depth + 1)).also { it.stackTrace = stackTrace }

/**
 * Error answers and the call log, without patient or personal data (R-23, R-46).
 *
 * The contract of every log line written here:
 * - no request or response bodies, and no `Authorization`, `X-Operator-Token` or `X-Sync-*` headers;
 * - no query string and no user: paths go through [redactedPath]. If calls ever need correlating, log
 *   `sha256(email).take(12)`, never the e-mail;
 * - exceptions are logged [redacted]: type and stack trace, never their messages.
 *
 * The only `StatusPages` of the server: add new exception mappings here as separate `exception<…>` entries, so the
 * nearest class wins over `Throwable` → 500.
 */
fun Application.installObservability() {
    install(RequestBodyLimit) { bodyLimit { MAX_REQUEST_BYTES } }
    install(StatusPages) {
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest) }
        exception<Throwable> { call, cause ->
            // Ktor's own HTTP exceptions (404, 413, 415, 504) keep the status they had without StatusPages.
            val known = defaultExceptionStatusCode(cause)
            if (known != null) return@exception call.respond(known)
            call.application.log.error("Unhandled {} {}", call.request.httpMethod.value, redactedPath(call.request.path()), cause.redacted())
            call.respond(HttpStatusCode.InternalServerError)
        }
    }
    install(CallLogging) {
        level = Level.INFO
        disableDefaultColors()
        format { call ->
            "${call.response.status()?.value} ${call.request.httpMethod.value} ${redactedPath(call.request.path())} ${call.processingTimeMillis()}ms"
        }
    }
}

/**
 * Prometheus metrics at `GET /metrics`, for a scraper that sends `Authorization: Bearer <token>` (A12, R-23, R-46).
 *
 * Only whitelisted labels: route template, method and status. The route label also goes through [metricRoute], and
 * calls that match no route share one `n/a` series, so neither a document nor an e-mail typed in a URL becomes a
 * label. Domain code counts with Micrometer's global `Metrics`, a no-op where this isn't installed (the desktop).
 *
 * Reserved names: `login_failures_total`; `sync_import_lines_total` and `sync_import_broken_total` (A04), without
 * labels or with `clinic` only.
 */
fun Application.installMetrics(token: String) {
    val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    registry.config().meterFilter(MeterFilter.replaceTagValues("route", { metricRoute(it) }))
    install(MicrometerMetrics) {
        this.registry = registry
        distinctNotRegisteredRoutes = false
    }
    Metrics.addRegistry(registry)
    monitor.subscribe(ApplicationStopped) { Metrics.removeRegistry(registry) }
    routing {
        get("/metrics") {
            val sent = call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ").orEmpty()
            if (!MessageDigest.isEqual(sent.toByteArray(), token.toByteArray())) return@get call.respond(HttpStatusCode.Unauthorized)
            call.respondText(registry.scrape(), ContentType.parse("text/plain; version=0.0.4"))
        }
    }
}

private val ROUTE_TEMPLATES = setOf("{document}", "{email}")

/**
 * Ktor's route string without its selectors (`(authenticate …)`, `(method:…)`), then [redactedPath], except for
 * the route's own `{document}` and `{email}` placeholders, which name the parameter, not a person.
 */
internal fun metricRoute(route: String): String =
    redactedPath(route.replace(Regex("/?\\([^)]*\\)"), "").ifEmpty { "/" }, keep = ROUTE_TEMPLATES)

/**
 * Whether [db] answers `SELECT 1` within [timeout], for `/health/ready` (A12, R-23). Never throws: a proxy only needs
 * yes or no.
 */
suspend fun databaseReady(db: Database, timeout: Duration = 1.seconds): Boolean =
    withTimeoutOrNull(timeout) {
        // ponytail: the timeout stops waiting, not the JDBC call; a hung connection still holds its thread
        withContext(Dispatchers.IO) { runCatching { transaction(db) { exec("SELECT 1") { } } }.isSuccess }
    } ?: false
