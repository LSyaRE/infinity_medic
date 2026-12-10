package com.luminesway.infinityclinic

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.*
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

/** R-23, R-46: patient documents and member e-mails travel in the path; the log only ever sees `*`. */
internal fun redactedPath(path: String): String {
    val segments = path.split('/')
    return segments.mapIndexed { i, segment -> if (i > 0 && segments[i - 1] in IDENTIFYING_PARENTS) "*" else segment }.joinToString("/")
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
 * Whether [db] answers `SELECT 1` within [timeout], for `/health/ready` (A12, R-23). Never throws: a proxy only needs
 * yes or no.
 */
suspend fun databaseReady(db: Database, timeout: Duration = 1.seconds): Boolean =
    withTimeoutOrNull(timeout) {
        // ponytail: the timeout stops waiting, not the JDBC call; a hung connection still holds its thread
        withContext(Dispatchers.IO) { runCatching { transaction(db) { exec("SELECT 1") { } } }.isSuccess }
    } ?: false
