package com.luminesway.infinityclinic

import web.navigator.navigator

class JsPlatform : Platform {
    private val userAgent = navigator.userAgent
    private val browserList = listOf("Chrome", "Firefox", "Safari", "Edge")

    override val name: String = userAgent.findAnyOf(browserList, ignoreCase = true)
        ?.let { (startIndex) -> userAgent.substring(startIndex).substringBefore(" ") }
        ?: "Unknown"

    override val commandKey: String? = webCommandKey(userAgent)
    override val appKeyIsAlt = true
}

actual fun getPlatform(): Platform = JsPlatform()
