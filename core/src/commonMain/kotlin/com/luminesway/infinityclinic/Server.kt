package com.luminesway.infinityclinic

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Port shared by the server and the apps. Not 8080: another local backend (Spring Boot) already uses it. */
const val SERVER_PORT = 9090

/** Returned by `GET /health`, so the apps can tell our server apart from anything else on the port. */
const val SERVICE_NAME = "infinity-clinic"

/** Body of `GET /health`. [version] is the server's [APP_VERSION]; empty from servers older than A06. */
@Serializable
data class HealthResponse(
    val service: String,
    val version: String = "",
    /** A09: the database's epoch, renewed by a restore; a sync that sees it change forgets its merge base. Empty from older servers. */
    val epoch: String = "",
)

/**
 * The JSON both sides use on the wire: unknown keys are skipped, so adding a field never breaks an older peer
 * (A06, R-12). `encodeDefaults`/`isLenient` match Ktor's `DefaultJson`, so what is sent doesn't change.
 */
val WireJson: Json = Json { encodeDefaults = true; isLenient = true; ignoreUnknownKeys = true }
