package com.luminesway.infinityclinic

import kotlinx.serialization.Serializable

/** Port shared by the server and the apps. Not 8080: another local backend (Spring Boot) already uses it. */
const val SERVER_PORT = 9090

/** Returned by `GET /health`, so the apps can tell our server apart from anything else on the port. */
const val SERVICE_NAME = "infinity-clinic"

@Serializable
data class HealthResponse(
    val service: String,
    /** A09: the database's epoch, renewed by a restore; a sync that sees it change forgets its merge base. Empty from older servers. */
    val epoch: String = "",
)
