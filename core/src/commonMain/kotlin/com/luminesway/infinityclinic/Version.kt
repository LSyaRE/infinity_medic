package com.luminesway.infinityclinic

/** Header every app sends with its [APP_VERSION]; the server answers 426 below [MIN_CLIENT_VERSION] (A06). */
const val CLIENT_VERSION_HEADER = "X-Client-Version"

/**
 * Oldest app the server still talks to. Raise it when every client must understand a change (a new required field,
 * a check sync must not skip, a field an old `PUT` would reset to null). R-12.
 */
const val MIN_CLIENT_VERSION = "1.0.0"

/** Whether [version] (major.minor.patch, whole numbers) is [min] or newer; false if either is malformed. */
fun isAtLeast(version: String, min: String): Boolean {
    fun parse(v: String) = v.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
    val a = parse(version) ?: return false
    val b = parse(min) ?: return false
    val diff = a.zip(b).firstOrNull { (x, y) -> x != y } ?: return true
    return diff.first > diff.second
}
