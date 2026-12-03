package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*

/**
 * Consultations of one patient (R-10). R-12: there is only list and create; a correction is a [create] with
 * [Consultation.replacesId]. Staff who don't see clinical data get [ApiResult.Rejected] (403, R-21).
 */
class ConsultationApi(
    /** Read on every call, so a change in Settings applies at once. */
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, document: String) =
        "${server()}/clinics/$clinicId/patients/${document.encodeURLPathPart()}/consultations"

    /** Every version, corrected ones included, in the order the patient was seen. The server logs a READ (R-22). */
    suspend fun list(token: String, clinicId: Long, document: String): ApiResult<List<Consultation>> = apiCall {
        client.get(url(clinicId, document)) { bearerAuth(token) }
    }

    /** [ApiResult.Conflict]: the original was already corrected by someone else; reload and correct the newest. */
    suspend fun create(token: String, clinicId: Long, document: String, consultation: Consultation): ApiResult<Consultation> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(consultation)
        }
    }
}
