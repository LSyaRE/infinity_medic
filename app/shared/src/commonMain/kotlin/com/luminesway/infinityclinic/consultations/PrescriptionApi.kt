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
 * Prescriptions of one patient (R-43). R-12: list and create only; voiding or reissuing is a [create] with
 * [Prescription.replacesId]. Issuing needs a prescribing staff type ([prescribes]), else [ApiResult.Rejected] (403).
 */
class PrescriptionApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, document: String) =
        "${server()}/clinics/$clinicId/patients/${document.encodeURLPathPart()}/prescriptions"

    /** Every prescription, voided ones included. The server logs a READ (R-22). With [syncPull], a sync listing (A02, R-22). */
    suspend fun list(token: String, clinicId: Long, document: String, syncPull: Boolean = false): ApiResult<List<Prescription>> = apiCall {
        client.get(url(clinicId, document)) {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }

    /**
     * [ApiResult.Conflict]: the original was already voided or reissued by someone else.
     * [syncedAt]: only for a desktop sync of the account's own record made on another server, its original time (R-11).
     */
    suspend fun create(token: String, clinicId: Long, document: String, prescription: Prescription, syncedAt: Long? = null): ApiResult<Prescription> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(prescription)
        }
    }

    /** The confidential PDF (R-40) of an issued prescription; the server logs a PRINT (R-22). */
    suspend fun pdf(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/pdf") { bearerAuth(token) }
    }
}
