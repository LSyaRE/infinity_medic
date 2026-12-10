package com.luminesway.infinityclinic

/**
 * F2 T2, R-23: the web origins allowed to call the central server from a browser, from CLINIC_WEB_ORIGINS
 * (comma-separated, each `https://…`; no fixed domain: every clinic's deployment sets its own). In [development]: null,
 * any origin. Outside it, a missing, empty or non-https list is a [ConfigError], so the server doesn't start open.
 */
fun webOrigins(env: Map<String, String>, development: Boolean): List<String>? {
    if (development) return null
    val origins = env["CLINIC_WEB_ORIGINS"].orEmpty().split(',').map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
    if (origins.isEmpty()) throw ConfigError("CLINIC_WEB_ORIGINS is required: the web app's origins, e.g. https://app.clinica.ec")
    origins.firstOrNull { !it.startsWith("https://") || it.length == "https://".length }
        ?.let { throw ConfigError("CLINIC_WEB_ORIGINS must list https:// origins only, not $it") }
    return origins
}

/** F2 T3, D3: the interface to listen on, from HOST; loopback by default, so only the local proxy reaches it. */
fun serverHost(env: String?): String = env?.trim()?.takeIf { it.isNotEmpty() } ?: "127.0.0.1"

/** F2 T3: whether X-Forwarded-* is trusted (TRUST_PROXY=true): only behind Caddy or a tunnel that sets it. */
fun trustProxy(env: String?): Boolean = env?.trim() == "true"
