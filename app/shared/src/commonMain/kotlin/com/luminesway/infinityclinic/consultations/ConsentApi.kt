package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER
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

    /** Every consent, revocations included, oldest first. The server logs a READ (R-22). With [syncPull], a sync listing (A02, R-22). */
    suspend fun list(token: String, clinicId: Long, document: String, syncPull: Boolean = false): ApiResult<List<Consent>> = apiCall {
        client.get(url(clinicId, document)) {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }

    /**
     * [ApiResult.Conflict]: someone already revoked it.
     * [syncedAt]: only for a desktop sync of the account's own record made on another server, its original time (R-11).
     */
    suspend fun create(token: String, clinicId: Long, document: String, consent: Consent, syncedAt: Long? = null): ApiResult<Consent> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(consent)
        }
    }

    /** Form 024 as PDF, to print and sign; the server logs a PRINT (R-22). */
    suspend fun pdf(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/pdf") { bearerAuth(token) }
    }

    /**
     * Adds the signed scan; [ApiResult.Conflict] if it already has one. [syncedAt] and [syncedBy]: only for a desktop
     * sync of a scan the account itself added on another server, when it did (R-11).
     */
    suspend fun attach(
        token: String, clinicId: Long, document: String, id: Long, bytes: ByteArray, syncedAt: Long? = null, syncedBy: String = "",
    ): ApiResult<ConsentAttachment> = apiCall {
        client.post("${url(clinicId, document)}/$id/attachment") {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(ConsentAttachment(Base64.encode(bytes), uploadedBy = syncedBy))
        }
    }

    /** The signed scan as stored (PNG, JPEG or PDF). With [syncPull], a sync copying it (A02, R-22). */
    suspend fun attachment(token: String, clinicId: Long, document: String, id: Long, syncPull: Boolean = false): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/attachment") {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }
}
