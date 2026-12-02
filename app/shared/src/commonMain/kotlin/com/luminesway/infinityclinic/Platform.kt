package com.luminesway.infinityclinic

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
