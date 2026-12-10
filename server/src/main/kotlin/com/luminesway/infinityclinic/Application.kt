package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AUTH_BEARER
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

/**
 * The central server. A07: on PostgreSQL from CLINIC_DB_URL (see [centralDb]); only in development (gradlew
 * :server:run) without it, on the SQLite file of [connectDatabase]. A wrong setting stops it with exit code 2.
 */
fun main() {
    val development = System.getProperty("io.ktor.development") == "true"
    val db = try {
        centralDb(System.getenv(), development)?.let { connectPostgres(centralDataSource(it)) } ?: connectDatabase()
    } catch (e: ConfigError) {
        System.err.println(e.message)
        exitProcess(2)
    }
    embeddedServer(Netty, port = serverPort(System.getenv("PORT")), host = "0.0.0.0") {
        module(db)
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
 */
fun startLocalServer(
    dbPath: String,
    port: Int = SERVER_PORT,
    key: String? = null,
    minClientVersion: String = MIN_CLIENT_VERSION,
    beforeMigrating: () -> Unit = {},
    identity: String? = null,
): Boolean = try {
    val db = connectDatabase(dbPath, key, beforeMigrating = beforeMigrating)
    embeddedServer(Netty, port = port, host = "127.0.0.1") {
        module(db, metricsToken = null, localIdentity = identity) // the desktop never exposes metrics, whatever its environment says
        requireClientVersion(minClientVersion)
    }.start(wait = false)
    true
} catch (e: java.net.BindException) {
    false
}

/**
 * [metricsToken]: `/metrics` exists only with it (A12, see [installMetrics]); the desktop passes null.
 * [localIdentity]: `GET` [LOCAL_IDENTITY_PATH] exists only with it, on the desktop's local server (F1 T8, R-23).
 */
fun Application.module(
    db: Database = connectDatabase(),
    operatorToken: String? = System.getenv("OPERATOR_TOKEN"),
    metricsToken: String? = System.getenv("METRICS_TOKEN"),
    localIdentity: String? = null,
) {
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
    val clinics = ClinicService(db) // the one instance (A11): clinicScope resolves every clinic call through it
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
        authRoutes(authService)
        val incidents = IncidentService(db)
        incidentRoutes(incidents, operatorToken) // operator only, no account: outside authenticate
        val exports = ExportService(db)
        authenticate(AUTH_BEARER) {
            clinicRoutes(clinics)
            // A11, R-21, R-24: the clinic is resolved once for every route below (404 to outsiders), and the clinical
            // ones answer 403 to staff outside the health chain. A new clinical route goes inside clinical { }.
            route("/clinics/{id}") {
                clinicScope(clinics) {
                    clinicEditRoutes(clinics)
                    patientRoutes(PatientService(db))
                    memberRoutes(MemberService(db), clinics)
                    clinicIncidentRoutes(incidents)
                    exportRoutes(exports)
                    clinical {
                        route("/patients/{document}") {
                            consultationRoutes(ConsultationService(db))
                            prescriptionRoutes(PrescriptionService(db))
                            restCertificateRoutes(RestCertificateService(db))
                            consentRoutes(ConsentService(db))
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
