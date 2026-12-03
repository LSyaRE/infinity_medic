package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlin.io.encoding.Base64

/**
 * Informed consents of one patient (R-15). R-12: only list, record, print and attach the scan once; revoking is a
 * [create] with [ConsentStatus.REVOCADO] and [Consent.replacesId].
 */
class ConsentApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, document: String) = "${server()}/clinics/$clinicId/patients/${document.encodeURLPathPart()}/consents"

    /** Every consent, revocations included, oldest first. The server logs a READ (R-22). */
    suspend fun list(token: String, clinicId: Long, document: String): ApiResult<List<Consent>> = apiCall {
        client.get(url(clinicId, document)) { bearerAuth(token) }
    }

    /** [ApiResult.Conflict]: someone already revoked it. */
    suspend fun create(token: String, clinicId: Long, document: String, consent: Consent): ApiResult<Consent> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(consent)
        }
    }

    /** Form 024 as PDF, to print and sign; the server logs a PRINT (R-22). */
    suspend fun pdf(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/pdf") { bearerAuth(token) }
    }

    /** Adds the signed scan; [ApiResult.Conflict] if it already has one. */
    suspend fun attach(token: String, clinicId: Long, document: String, id: Long, bytes: ByteArray): ApiResult<ConsentAttachment> = apiCall {
        client.post("${url(clinicId, document)}/$id/attachment") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(ConsentAttachment(Base64.encode(bytes)))
        }
    }

    /** The signed scan as stored (PNG, JPEG or PDF). */
    suspend fun attachment(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/attachment") { bearerAuth(token) }
    }
}
