package com.luminesway.infinityclinic

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.metrics.micrometer.*
import io.ktor.server.routing.*
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.auth.MFA_REQUIRED
import com.luminesway.infinityclinic.clinics.MfaRequiredException
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Metrics
import io.micrometer.core.instrument.MultiGauge
import io.micrometer.core.instrument.Tags
import io.micrometer.core.instrument.config.MeterFilter
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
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
        // F4, R-24, D4: thrown by ClinicService.get, also from clinicScope's AuthenticationChecked hook.
        exception<MfaRequiredException> { call, _ -> call.respond(HttpStatusCode.Forbidden, MFA_REQUIRED) }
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
 * Reserved names: `login_failures_total`, `rate_limited_total`; `sync_import_lines_total` and
 * `sync_import_broken_total` (A04), without labels or with `clinic` only. Domain gauges are read from [db] on each
 * scrape ([DomainGauges]), so they hold with any number of instances.
 */
fun Application.installMetrics(token: String, db: Database) {
    val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    registry.config().meterFilter(MeterFilter.replaceTagValues("route", { metricRoute(it) }))
    install(MicrometerMetrics) {
        this.registry = registry
        distinctNotRegisteredRoutes = false
    }
    Metrics.addRegistry(registry)
    monitor.subscribe(ApplicationStopped) { Metrics.removeRegistry(registry) }
    val gauges = DomainGauges(registry)
    routing {
        get("/metrics") {
            val sent = call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ").orEmpty()
            if (!MessageDigest.isEqual(sent.toByteArray(), token.toByteArray())) return@get call.respond(HttpStatusCode.Unauthorized)
            withContext(Dispatchers.IO) { gauges.refresh(db) }
            call.respondText(registry.scrape(), ContentType.parse("text/plain; version=0.0.4"))
        }
    }
}

/**
 * A12: gauges of [OpsChecks] and [NodeStatus], refreshed from the database. Labels: `clinic` (internal id), `node`
 * (the computer's UUID) and `check` (a fixed name with a clinic id at most); never a document or a name (R-46).
 * - `access_log_verified{clinic}`: 1 if the clinic's access log verified on the last run (R-22, R-25);
 * - `backup_restore_test_ok`: 1 if the last restore test passed (A07);
 * - `ops_check_age_seconds{check}`: time since each check last ran, so a check that stops running alerts too;
 * - `node_last_sync_age_seconds{clinic,node}`, `node_backup_age_seconds{clinic,node}`: what desktops report (R-26).
 */
private class DomainGauges(registry: MeterRegistry) {
    private val accessLog = MultiGauge.builder("access_log_verified").register(registry)
    private val restoreTest = MultiGauge.builder("backup_restore_test_ok").register(registry)
    private val checkAge = MultiGauge.builder("ops_check_age_seconds").register(registry)
    private val nodeSync = MultiGauge.builder("node_last_sync_age_seconds").register(registry)
    private val nodeBackup = MultiGauge.builder("node_backup_age_seconds").register(registry)

    fun refresh(db: Database, now: Long = System.currentTimeMillis()) {
        val (checks, nodes) = transaction(db) { OpsChecks.selectAll().toList() to NodeStatus.selectAll().toList() }
        fun age(at: Long) = (now - at) / 1000.0
        fun flag(ok: Boolean) = if (ok) 1 else 0
        accessLog.register(checks.mapNotNull { r ->
            r[OpsChecks.name].removePrefix(ACCESS_LOG_CHECK).takeIf { it != r[OpsChecks.name] }?.let { MultiGauge.Row.of(Tags.of("clinic", it), flag(r[OpsChecks.ok])) }
        }, true)
        restoreTest.register(checks.filter { it[OpsChecks.name] == RESTORE_TEST_CHECK }.map { MultiGauge.Row.of(Tags.empty(), flag(it[OpsChecks.ok])) }, true)
        checkAge.register(checks.map { MultiGauge.Row.of(Tags.of("check", it[OpsChecks.name]), age(it[OpsChecks.at])) }, true)
        fun nodeRows(at: Column<Long?>) = nodes.mapNotNull { r ->
            r[at]?.let { MultiGauge.Row.of(Tags.of("clinic", r[NodeStatus.clinicId].toString(), "node", r[NodeStatus.nodeId]), age(it)) }
        }
        nodeSync.register(nodeRows(NodeStatus.lastSyncOkAt), true)
        nodeBackup.register(nodeRows(NodeStatus.backupLastOkAt), true)
    }
}

/** Prefix of the [OpsChecks] rows of the access-log verification, followed by the clinic id (A12, F6). */
const val ACCESS_LOG_CHECK = "access_log:"

/**
 * A12, R-22, R-25: verifies the access log and records one [OpsChecks] row per clinic (`access_log:<id>`), which the
 * metrics and the desktop's telemetry read. Runs hourly as the job `verify-access-logs`, on the desktop too.
 * ponytail: full chain each hour, and one chain for every clinic until A03 splits it; F6 verifies from the last
 * checkpoint once it lands, under the same job name and rows.
 */
fun verifyAccessLogs(db: Database, now: Long = System.currentTimeMillis()) {
    val clinics = transaction(db) { AccessLogTable.select(AccessLogTable.clinicId).withDistinct().map { it[AccessLogTable.clinicId] } }
    if (clinics.isEmpty()) return
    val ok = verifyAccessLog(db)
    clinics.forEach { recordCheck(db, "$ACCESS_LOG_CHECK$it", ok, now) }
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
