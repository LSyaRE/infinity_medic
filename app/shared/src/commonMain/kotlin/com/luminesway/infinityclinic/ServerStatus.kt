package com.luminesway.infinityclinic

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.server_connected
import com.luminesway.infinityclinic.resources.server_disconnected
import com.luminesway.infinityclinic.resources.server_retry
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.getString

internal val defaultHttpClient by lazy {
    HttpClient {
        install(ContentNegotiation) { json(WireJson) }
        install(HttpTimeout) { requestTimeoutMillis = 5_000 }
        // A06, R-12: the server answers 426 to apps without it or older than MIN_CLIENT_VERSION.
        defaultRequest { header(CLIENT_VERSION_HEADER, APP_VERSION) }
    }
}

/** True only if our own server answers, not just anything listening on the port. */
suspend fun isServerUp(baseUrl: String = currentServerUrl, client: HttpClient = defaultHttpClient): Boolean =
    try {
        val response = client.get("$baseUrl/health")
        // /health is exempt from the version check, but a proxy in front could still answer 426.
        if (response.status == HttpStatusCode.UpgradeRequired) clientOutdated = true
        response.status == HttpStatusCode.OK && response.body<HealthResponse>().service == SERVICE_NAME
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        false
    }

/** A09: the epoch of the database behind [baseUrl] (empty from a server older than epochs); null if it doesn't answer. */
internal suspend fun serverEpoch(baseUrl: String, client: HttpClient = defaultHttpClient): String? =
    try {
        val response = client.get("$baseUrl/health")
        if (response.status == HttpStatusCode.OK) response.body<HealthResponse>().epoch else null
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

private const val CHECK_INTERVAL_MS = 10_000L

/** Last known server state, for the header's offline badge. null = not checked yet. One watcher per app. */
var serverUp by mutableStateOf<Boolean?>(null)
    private set

/** A06, R-12: the server answered 426; the app must be updated. Stays true until restart. */
var clientOutdated by mutableStateOf(false)
    internal set

/**
 * H7: whether a check that found the server [up] shows a snackbar, given the last state shown ([lastUp], null before
 * the first check or after «Reintentar») and whether the connection was [lost] earlier in this session. "Disconnected"
 * shows on every change to it; "connected" only when the connection comes back, never on start or sign-in.
 */
internal fun showsServerNotice(up: Boolean, lastUp: Boolean?, lost: Boolean): Boolean = up != lastUp && (!up || lost)

/** Checks the server periodically and shows a snackbar when the connection is lost or comes back ([showsServerNotice]). */
@Composable
fun ServerStatusWatcher(snackbar: SnackbarHostState) {
    // Restarts when Settings › Server points somewhere else, so the new server is checked at once.
    LaunchedEffect(currentServerUrl) {
        val retryNow = Channel<Unit>(Channel.CONFLATED)
        var lastUp: Boolean? = null
        var lost = false
        while (true) {
            val up = isServerUp()
            serverUp = up
            val show = showsServerNotice(up, lastUp, lost)
            if (!up) lost = true
            if (up != lastUp) lastUp = up
            if (show) {
                snackbar.currentSnackbarData?.dismiss()
                // showSnackbar suspends until dismissed, so it runs apart from the polling loop.
                launch {
                    val result = snackbar.showSnackbar(
                        getString(if (up) Res.string.server_connected else Res.string.server_disconnected),
                        actionLabel = if (up) null else getString(Res.string.server_retry),
                        withDismissAction = true,
                        // "Disconnected" stays until the connection is back or the user closes it.
                        duration = if (up) SnackbarDuration.Short else SnackbarDuration.Indefinite,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        lastUp = null // show the outcome of the retry, even if still disconnected
                        retryNow.trySend(Unit)
                    }
                }
            }
            withTimeoutOrNull(CHECK_INTERVAL_MS) { retryNow.receive() }
        }
    }
}
