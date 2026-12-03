package com.luminesway.infinityclinic

/** Touch devices get no hint; Apple keyboards use ⌘. */
internal fun webCommandKey(userAgent: String): String? = when {
    listOf("Mobi", "Android", "iPhone", "iPad").any { it in userAgent } -> null
    "Mac" in userAgent -> "⌘"
    else -> "Ctrl "
}
