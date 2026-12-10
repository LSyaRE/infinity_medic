package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*

/**
 * Rest certificates of one patient (R-44). R-12: only list, issue and print; annulling is an [issue] with
 * [RestCertificate.replacesId]. Staff who can't see clinical data or issue certificates get [ApiResult.Rejected].
 */
class RestCertificateApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, document: String) =
        "${server()}/clinics/$clinicId/patients/${document.encodeURLPathPart()}/rest-certificates"

    /** Every certificate, annulled ones included, oldest first. The server logs a READ (R-22). With [syncPull], a sync listing (A02, R-22). */
    suspend fun list(token: String, clinicId: Long, document: String, syncPull: Boolean = false): ApiResult<List<RestCertificate>> = apiCall {
        client.get(url(clinicId, document)) {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }

    /**
     * [ApiResult.Conflict]: the original was already annulled by someone else.
     * [syncedAt]: only for a desktop sync of the account's own record made on another server, its original time (R-11).
     */
    suspend fun issue(token: String, clinicId: Long, document: String, certificate: RestCertificate, syncedAt: Long? = null): ApiResult<RestCertificate> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(certificate)
        }
    }

    /** The certificate as PDF on the clinic's letterhead; the server logs a PRINT (R-22). */
    suspend fun pdf(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/pdf") { bearerAuth(token) }
    }
}
