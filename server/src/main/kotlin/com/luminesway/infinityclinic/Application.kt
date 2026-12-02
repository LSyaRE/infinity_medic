package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthService
import com.luminesway.infinityclinic.auth.authRoutes
import com.luminesway.infinityclinic.auth.installBearer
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

fun main() {
    embeddedServer(Netty, port = SERVER_PORT, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module(authService: AuthService = AuthService()) {
    install(ContentNegotiation) { json() }
    // Needed by the web app, served from a different origin. Auth uses bearer tokens, not cookies.
    // ponytail: any origin allowed; restrict to the real web domain before going to production.
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
    }
    install(Authentication) { installBearer(authService) }
    routing {
        get("/") {
            call.respondText(sayHello("Ktor"))
        }
        get("/health") {
            call.respond(HealthResponse(SERVICE_NAME))
        }
        authRoutes(authService)
    }
}
