package com.luminesway.infinityclinic

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import org.slf4j.event.Level

/** R-23: patient documents travel in the path; the log only ever sees `*`. */
internal fun redactedPath(path: String): String {
    val segments = path.split('/')
    return segments.mapIndexed { i, segment -> if (i > 0 && segments[i - 1] == "patients") "*" else segment }.joinToString("/")
}

/**
 * Error answers and the call log, without patient data (R-23).
 *
 * The only `StatusPages` of the server: add new exception mappings here as separate `exception<…>` entries.
 */
fun Application.installObservability() {
    install(StatusPages) {
        exception<BadRequestException> { call, _ -> call.respond(HttpStatusCode.BadRequest) }
        exception<Throwable> { call, cause ->
            // Ktor's own HTTP exceptions (404, 413, 415, 504) keep the status they had without StatusPages.
            val known = defaultExceptionStatusCode(cause)
            if (known != null) return@exception call.respond(known)
            call.application.log.error("Unhandled {} {}", call.request.httpMethod.value, redactedPath(call.request.path()), cause)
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
