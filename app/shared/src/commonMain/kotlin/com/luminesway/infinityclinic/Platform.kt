package com.luminesway.infinityclinic

interface Platform {
    val name: String

    /** Base URL of the Ktor server. */
    val serverUrl: String get() = "http://localhost:$SERVER_PORT"
}

expect fun getPlatform(): Platform
