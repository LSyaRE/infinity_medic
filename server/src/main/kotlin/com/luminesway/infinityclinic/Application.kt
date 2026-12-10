package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.AppointmentService
import com.luminesway.infinityclinic.agenda.ScheduleService
import com.luminesway.infinityclinic.agenda.appointmentRoutes
import com.luminesway.infinityclinic.agenda.scheduleRoutes
import com.luminesway.infinityclinic.medications.MedicationService
import com.luminesway.infinityclinic.medications.medicationRoutes
import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.auth.AuthService
import com.luminesway.infinityclinic.auth.authRoutes
import com.luminesway.infinityclinic.auth.installBearer
import com.luminesway.infinityclinic.auth.LoginThrottle
import com.luminesway.infinityclinic.auth.MfaService
import com.luminesway.infinityclinic.auth.mfaResetRoute
import com.luminesway.infinityclinic.auth.mfaRoutes
import com.luminesway.infinityclinic.consultations.ConsultationService
import com.luminesway.infinityclinic.patients.HistoryPdfService
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.historyPdfRoutes
import com.luminesway.infinityclinic.consultations.ConsentService
import com.luminesway.infinityclinic.consultations.RestCertificateService
import com.luminesway.infinityclinic.consultations.consentRoutes
import com.luminesway.infinityclinic.consultations.ExamOrderService
import com.luminesway.infinityclinic.consultations.examOrderRoutes
import com.luminesway.infinityclinic.consultations.restCertificateRoutes
import com.luminesway.infinityclinic.consultations.PrescriptionService
import com.luminesway.infinityclinic.consultations.prescriptionRoutes
import com.luminesway.infinityclinic.clinics.ClinicService
import com.luminesway.infinityclinic.clinics.MemberService
import com.luminesway.infinityclinic.clinics.clinicRoutes
import com.luminesway.infinityclinic.clinics.clinicEditRoutes
import com.luminesway.infinityclinic.clinics.clinicScope
import com.luminesway.infinityclinic.clinics.clinical
import com.luminesway.infinityclinic.clinics.memberRoutes
import com.luminesway.infinityclinic.clinics.patientExportRoute
import com.luminesway.infinityclinic.patients.patientRoutes
import com.luminesway.infinityclinic.consultations.consultationRoutes
import com.luminesway.infinityclinic.incidents.clinicIncidentRoutes
import com.luminesway.infinityclinic.clinics.ExportService
import com.luminesway.infinityclinic.clinics.exportRoutes
import com.luminesway.infinityclinic.incidents.IncidentService
import com.luminesway.infinityclinic.incidents.incidentRoutes
import com.luminesway.infinityclinic.reports.ReportService
import com.luminesway.infinityclinic.reports.reportRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.forwardedheaders.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.accessLogKeyOf
import com.luminesway.infinityclinic.audit.verifyAccessLogs
import java.io.File
import com.luminesway.infinityclinic.clinics.telemetryRoutes

/**
 * The central server. A07: on PostgreSQL from CLINIC_DB_URL (see [centralDb]); only in development (gradlew
 * :server:run) without it, on the SQLite file of [connectDatabase]. A wrong setting stops it with exit code 2.
 * F2 T2/T3 (R-23, D3): CORS only for CLINIC_WEB_ORIGINS ([webOrigins]); listens on HOST ([serverHost], loopback by
 * default) and trusts X-Forwarded-For only with TRUST_PROXY=true ([trustProxy]), behind Caddy or a tunnel.
 * With [args], runs an operator command instead (`verify-restore`, `adopt-restore`: see [runOperatorCommand]).
 */
fun main(args: Array<String>) {
    if (args.isNotEmpty()) runOperatorCommand(args.toList())
    val development = System.getProperty("io.ktor.development") == "true"
    val env = System.getenv()
    val (db, origins, logKey) = try {
        val logKey = accessLogKey(env, development) // F6, R-22: read first, so a missing key stops it before connecting
        val db = centralDb(env, development)?.let { connectPostgres(centralDataSource(it)) } ?: connectDatabase()
        Triple(db, webOrigins(env, development), logKey)
    } catch (e: ConfigError) {
        System.err.println(e.message)
        exitProcess(2)
    }
    val anchorDir = env["ACCESS_LOG_ANCHOR_DIR"]?.takeIf { it.isNotBlank() }?.let(::File)
    embeddedServer(Netty, port = serverPort(env["PORT"]), host = serverHost(env["HOST"])) {
        if (anchorDir == null && !development) log.warn("Access log anchor is off (R-22): set ACCESS_LOG_ANCHOR_DIR")
        // F4, R-24, D4: MFA on unless CLINIC_REQUIRE_MFA is exactly "false" (see the plan's rollout order: clients first).
        module(
            db, origins = origins, trustProxy = trustProxy(env["TRUST_PROXY"]), accessLogKey = logKey, anchorDir = anchorDir,
            requireMfa = env["CLINIC_REQUIRE_MFA"] != "false",
        )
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
 * [identity] is answered at [LOCAL_IDENTITY_PATH] (F1 T8, R-23), so another window can tell this server is the app's.
 * The access log is keyed with [deriveAccessLogKey] of [key], with its checkpoints in [anchorDir] (F6, R-22).
 * [requireMfa]: only tests turn it on, to play a central server that asks for the second factor (F4, D4).
 */
fun startLocalServer(
    dbPath: String,
    port: Int = SERVER_PORT,
    key: String? = null,
    minClientVersion: String = MIN_CLIENT_VERSION,
    beforeMigrating: () -> Unit = {},
    identity: String? = null,
    anchorDir: File? = null,
    requireMfa: Boolean = false,
): Boolean = try {
    val db = connectDatabase(dbPath, key, beforeMigrating = beforeMigrating)
    embeddedServer(Netty, port = port, host = "127.0.0.1") {
        // The desktop never exposes metrics, whatever its environment says, and never asks for a second factor (only
        // tests pass requireMfa): its database is already locked by the system's key (R-23, F4 D4).
        module(
            db, metricsToken = null, localIdentity = identity, accessLogKey = key?.let(::deriveAccessLogKey), anchorDir = anchorDir,
            requireMfa = requireMfa,
        )
        requireClientVersion(minClientVersion)
    }.start(wait = false)
    true
} catch (e: java.net.BindException) {
    false
}

/**
 * [metricsToken]: `/metrics` exists only with it (A12, see [installMetrics]); the desktop passes null.
 * [localIdentity]: `GET` [LOCAL_IDENTITY_PATH] exists only with it, on the desktop's local server (F1 T8, R-23).
 * [origins]: the web origins CORS allows (F2 T2, R-23, see [webOrigins]); null allows any (tests, the desktop's local
 * server, development). Read from the environment only in [main], so callers here never need it set.
 * [trustProxy]: the client IP comes from X-Forwarded-For (F2 T3), only behind Caddy or a tunnel; the desktop never.
 * [accessLogKey]: signs the access log (F6, R-22, see [setAccessLogKey]); null leaves a key set before as it is.
 * [anchorDir]: where the access log's checkpoints go ([AccessLogAnchor]); null: verified from the chain alone.
 * [requireMfa]: the health chain and administrators need a second factor to open a clinic (F4, R-24, D4); only the
 * central server ([main]), so it is off by default.
 */
fun Application.module(
    db: Database = connectDatabase(),
    operatorToken: String? = System.getenv("OPERATOR_TOKEN"),
    metricsToken: String? = System.getenv("METRICS_TOKEN"),
    localIdentity: String? = null,
    origins: List<String>? = null,
    trustProxy: Boolean = false,
    accessLogKey: ByteArray? = null,
    anchorDir: File? = null,
    requireMfa: Boolean = false,
) {
    accessLogKey?.let { setAccessLogKey(db, it) }
    val anchor = anchorDir?.let { AccessLogAnchor(it, accessLogKeyOf(db)) }
    // F6, R-22, R-25: each clinic's log verified from its checkpoint every hour, here and on the desktop (A12 reads it).
    scheduleJob(db, "verify-access-logs", 1.hours) { verifyAccessLogs(db, anchor) }
    val authService = AuthService(db)
    val mfa = MfaService(db, authService)
    if (trustProxy) install(XForwardedHeaders)
    metricsToken?.takeIf { it.isNotBlank() }?.let { installMetrics(it, db) }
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
    install(CORS) {
        if (origins == null) anyHost()
        else origins.forEach { allowHost(it.removePrefix("https://"), schemes = listOf("https")) }
        // Ktor only allows GET, POST and HEAD by default: without these, every edit and delete fails in the browser.
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        // A06: every app call carries it; without this the browser's preflight blocks the whole web app.
        allowHeader(CLIENT_VERSION_HEADER)
    }
    install(Authentication) { installBearer(authService) }
    val clinics = ClinicService(db, requireMfa) // the one instance (A11): clinicScope resolves every clinic call through it
    routing {
        get("/") {
            call.respondText(sayHello("Ktor"))
        }
        get("/health") {
            call.respond(HealthResponse(SERVICE_NAME, APP_VERSION, databaseEpoch(db)))
        }
        // A12, R-23: the process is up / it also reaches its database. Exempt from requireClientVersion like /health.
        localIdentity?.let { identity -> get(LOCAL_IDENTITY_PATH) { call.respondText(identity) } }
        get("/health/live") { call.respond(HttpStatusCode.OK) }
        get("/health/ready") { call.respond(if (databaseReady(db)) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable) }
        val throttle = LoginThrottle()
        authRoutes(authService, throttle, mfa)
        mfaRoutes(mfa, throttle) // F4, R-24
        val incidents = IncidentService(db)
        incidentRoutes(incidents, operatorToken) // operator only, no account: outside authenticate
        mfaResetRoute(mfa, operatorToken) // F4: same operator token
        val exports = ExportService(db, anchor)
        authenticate(AUTH_BEARER) {
            clinicRoutes(clinics)
            // A11, R-21, R-24: the clinic is resolved once for every route below (404 to outsiders), and the clinical
            // ones answer 403 to staff outside the health chain. A new clinical route goes inside clinical { }.
            route("/clinics/{id}") {
                clinicScope(clinics) {
                    clinicEditRoutes(clinics)
                    patientRoutes(PatientService(db, anchor))
                    memberRoutes(MemberService(db), clinics)
                    clinicIncidentRoutes(incidents)
                    exportRoutes(exports)
                    telemetryRoutes(db) // A12: desktops' health, administrators only
                    // F8: the agenda is administrative (reception books), so outside clinical { } (R-21).
                    scheduleRoutes(ScheduleService(db))
                    appointmentRoutes(AppointmentService(db))
                    // Medication catalog: administrative, outside clinical { } (R-21); prescribers and admin write.
                    medicationRoutes(MedicationService(db))
                    // F10: counts only, no patient (R-21); workers get 403 and consultations reach the health chain only.
                    reportRoutes(ReportService(db))
                    clinical {
                        route("/patients/{document}") {
                            consultationRoutes(ConsultationService(db))
                            prescriptionRoutes(PrescriptionService(db))
                            restCertificateRoutes(RestCertificateService(db))
                            consentRoutes(ConsentService(db))
                            examOrderRoutes(ExamOrderService(db))
                            historyPdfRoutes(HistoryPdfService(db))
                            patientExportRoute(exports)
                        }
                    }
                }
            }
        }
    }
}

/** Test account, created only in development mode. Public on purpose: never enable development mode in production. */
const val DEMO_EMAIL = "demo@clinica.com"
const val DEMO_PASSWORD = "demo12345"
