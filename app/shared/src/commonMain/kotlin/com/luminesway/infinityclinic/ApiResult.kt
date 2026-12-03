package com.luminesway.infinityclinic

import io.ktor.client.call.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException

/** Outcome of a call to our server, for every API that needs a session. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    /** The token is no longer valid (e.g. the server restarted): sign in again. */
    data object SessionExpired : ApiResult<Nothing>
    /** Already exists (e.g. a patient with that document in this clinic). */
    data object Conflict : ApiResult<Nothing>
    /** The server refused the data (400, or 403 for a wrong password): retrying as is won't help, the data must change. */
    data object Rejected : ApiResult<Nothing>
    /** Network down or server error: nothing was saved, retrying may work. */
    data object Failed : ApiResult<Nothing>
}

internal suspend inline fun <reified T> apiCall(request: () -> HttpResponse): ApiResult<T> =
    try {
        val response = request()
        when (response.status) {
            HttpStatusCode.OK, HttpStatusCode.Created -> ApiResult.Ok(response.body<T>())
            HttpStatusCode.Unauthorized -> ApiResult.SessionExpired
            HttpStatusCode.Conflict -> ApiResult.Conflict
            HttpStatusCode.BadRequest, HttpStatusCode.Forbidden -> ApiResult.Rejected
            else -> ApiResult.Failed
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        ApiResult.Failed
    }
