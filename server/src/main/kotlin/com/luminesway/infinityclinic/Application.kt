package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.auth.AuthService
import com.luminesway.infinityclinic.auth.authRoutes
import com.luminesway.infinityclinic.auth.installBearer
import com.luminesway.infinityclinic.consultations.ConsultationService
import com.luminesway.infinityclinic.patients.HistoryPdfService
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.historyPdfRoutes
import com.luminesway.infinityclinic.consultations.ConsentService
import com.luminesway.infinityclinic.consultations.RestCertificateService
import com.luminesway.infinityclinic.consultations.consentRoutes
import com.luminesway.infinityclinic.consultations.restCertificateRoutes
import com.luminesway.infinityclinic.consultations.PrescriptionService
import com.luminesway.infinityclinic.consultations.prescriptionRoutes
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.MemberService
import com.luminesway.infinityclinic.clinics.clinicRoutes
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.clinics.exportRoutes
import com.luminesway.infinityclinic.incidents.IncidentService
import com.luminesway.infinityclinic.incidents.incidentRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.accessLogKeyOf
import com.luminesway.infinityclinic.audit.verifyAccessLogs
import java.io.File

/**
 * The central server. A07: on PostgreSQL from CLINIC_DB_URL (see [centralDb]); only in development (gradlew
 * :server:run) without it, on the SQLite file of [connectDatabase]. A wrong setting stops it with exit code 2.
 */
fun main() {
    val development = System.getProperty("io.ktor.development") == "true"
    val (db, logKey) = try {
        val env = System.getenv()
        val logKey = accessLogKey(env, development) // F6, R-22: read first, so a missing key stops it before connecting
        (centralDb(env, development)?.let { connectPostgres(centralDataSource(it)) } ?: connectDatabase()) to logKey
    } catch (e: ConfigError) {
        System.err.println(e.message)
        exitProcess(2)
    }
    val anchorDir = System.getenv("ACCESS_LOG_ANCHOR_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
    embeddedServer(Netty, port = serverPort(System.getenv("PORT")), host = "0.0.0.0") {
        if (anchorDir == null && !development) log.warn("Access log anchor is off (R-22): set ACCESS_LOG_ANCHOR_DIR")
        module(db, accessLogKey = logKey, anchorDir = anchorDir)
        requireClientVersion()
    }.start(wait = true)
}

/**
 * The central server's port: [env] (the `PORT` environment variable) if it holds a number, else [SERVER_PORT].
 * Lets it run next to the desktop app, which keeps [SERVER_PORT], to try sync on one computer.
 */
internal fun serverPort(env: String?): Int = env?.trim()?.toIntOrNull() ?: SERVER_PORT

/**
 * Starts the server inside another program (the desktop app) on this computer only, with its SQLite file at
 * [dbPath], encrypted with [key] if given (R-23, see [connectDatabase]). Returns false if the port is already taken,
 * e.g. by another open window or `gradlew :server:run`. The database opens first, so a wrong key fails here, loudly.
 * Apps older than [minClientVersion] get 426 (A06, R-12; tests raise it to play an outdated desktop).
 * [beforeMigrating] runs before a schema migration (A07, R-23: the desktop backs up there, see [connectDatabase]).
 * The access log is keyed with [deriveAccessLogKey] of [key], with its checkpoints in [anchorDir] (F6, R-22).
 */
fun startLocalServer(
    dbPath: String,
    port: Int = SERVER_PORT,
    key: String? = null,
    minClientVersion: String = MIN_CLIENT_VERSION,
    beforeMigrating: () -> Unit = {},
    anchorDir: File? = null,
): Boolean = try {
    val db = connectDatabase(dbPath, key, beforeMigrating = beforeMigrating)
    embeddedServer(Netty, port = port, host = "127.0.0.1") {
        // The desktop never exposes metrics, whatever its environment says.
        module(db, metricsToken = null, accessLogKey = key?.let(::deriveAccessLogKey), anchorDir = anchorDir)
        requireClientVersion(minClientVersion)
    }.start(wait = false)
    true
} catch (e: java.net.BindException) {
    false
}

/**
 * [metricsToken]: `/metrics` exists only with it (A12, see [installMetrics]); the desktop passes null.
 * [accessLogKey]: signs the access log (F6, R-22, see [setAccessLogKey]); null leaves a key set before as it is.
 * [anchorDir]: where the access log's checkpoints go ([AccessLogAnchor]); null: verified from the chain alone.
 */
fun Application.module(
    db: Database = connectDatabase(),
    operatorToken: String? = System.getenv("OPERATOR_TOKEN"),
    metricsToken: String? = System.getenv("METRICS_TOKEN"),
    accessLogKey: ByteArray? = null,
    anchorDir: File? = null,
) {
    accessLogKey?.let { setAccessLogKey(db, it) }
    val anchor = anchorDir?.let { AccessLogAnchor(it, accessLogKeyOf(db)) }
    // F6, R-22, R-25: each clinic's log verified from its checkpoint every hour, here and on the desktop (A12 reads it).
    scheduleJob(db, "verify-access-logs", 1.hours) { verifyAccessLogs(db, anchor) }
    val authService = AuthService(db)
    metricsToken?.takeIf { it.isNotBlank() }?.let { installMetrics(it) }
    // Development only (IntelliJ runs with -Dio.ktor.development=true): a known account to try the app.
    // register() ignores an existing email, so restarts don't fail or reset its password.
    if (developmentMode) authService.register(DEMO_EMAIL, DEMO_PASSWORD)
    // Closed accounts are erased a year after closing: checked at start-up and then once a day, on one instance (A07).
    scheduleJob(db, "purge-closed-accounts", 1.days) { purgeClosedAccounts(db) }
    // F1 T3, R-23: expired sessions are dropped once a day.
    scheduleJob(db, "purge-expired-sessions", 1.days) { authService.purgeExpiredSessions() }
    installObservability()
    install(ContentNegotiation) { json(WireJson) }
    // Needed by the web app, served from a different origin. Auth uses bearer tokens, not cookies.
    // ponytail: any origin allowed; restrict to the real web domain before going to production.
    install(CORS) {
        anyHost()
        // Ktor only allows GET, POST and HEAD by default: without these, every edit and delete fails in the browser.
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        // A06: every app call carries it; without this the browser's preflight blocks the whole web app.
        allowHeader(CLIENT_VERSION_HEADER)
    }
    install(Authentication) { installBearer(authService) }
    routing {
        get("/") {
            call.respondText(sayHello("Ktor"))
        }
        get("/health") {
            call.respond(HealthResponse(SERVICE_NAME, APP_VERSION, databaseEpoch(db)))
        }
        // A12, R-23: the process is up / it also reaches its database. Exempt from requireClientVersion like /health.
        get("/health/live") { call.respond(HttpStatusCode.OK) }
        get("/health/ready") { call.respond(if (databaseReady(db)) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable) }
        authRoutes(authService)
        clinicRoutes(ClinicService(db), PatientService(db, anchor), MemberService(db), ConsultationService(db))
        incidentRoutes(IncidentService(db), ClinicService(db), operatorToken)
        exportRoutes(ExportService(db, anchor), ClinicService(db))
        historyPdfRoutes(HistoryPdfService(db), ClinicService(db))
        restCertificateRoutes(RestCertificateService(db), ClinicService(db))
        prescriptionRoutes(PrescriptionService(db), ClinicService(db))
        consentRoutes(ConsentService(db), ClinicService(db))
    }
}

/** Test account, created only in development mode. Public on purpose: never enable development mode in production. */
const val DEMO_EMAIL = "demo@clinica.com"
const val DEMO_PASSWORD = "demo12345"
