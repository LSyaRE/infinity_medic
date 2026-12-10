package com.luminesway.infinityclinic

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

private const val IDENTITY_FILE = "server.identity"

/** F1 T8, R-23: a fresh secret for the local server to answer at [LOCAL_IDENTITY_PATH]: 32 random bytes, Base64url. */
fun newLocalIdentity(): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })

/** Writes [identity] in [dir] (the app's data folder, inside the user's profile), once its server holds the port. */
fun saveLocalIdentity(dir: File, identity: String) = File(dir, IDENTITY_FILE).writeText(identity)

/**
 * F1 T8, R-23: whether the server on [port] is another window of this app, i.e. answers [LOCAL_IDENTITY_PATH] with the
 * secret in [dir]. No file, no answer or another answer: it is not, and the app must not send it credentials.
 * [fetch] gets the URL and returns the body, or null on any failure ([httpGet] in the app).
 */
fun isOwnLocalServer(dir: File, port: Int, fetch: (String) -> String?): Boolean {
    val expected = File(dir, IDENTITY_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val answer = fetch("http://127.0.0.1:$port$LOCAL_IDENTITY_PATH")?.trim() ?: return false
    return MessageDigest.isEqual(answer.toByteArray(), expected.toByteArray())
}

/** GET [url] with a 2 s timeout; the body on 200, else null. Sends the app version, which the local server requires (A06). */
fun httpGet(url: String): String? = try {
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(2)).header(CLIENT_VERSION_HEADER, APP_VERSION).build()
    client.send(request, HttpResponse.BodyHandlers.ofString()).takeIf { it.statusCode() == 200 }?.body()
} catch (e: Exception) {
    null
}
