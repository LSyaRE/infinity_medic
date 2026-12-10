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
 * Lab and imaging orders of one patient (F9). R-12: only list, order, print and attach the result once; annulling is a
 * [create] with [ExamOrderStatus.ANULADA] and [ExamOrder.replacesId]. Ordering needs [ordersExams], else
 * [ApiResult.Rejected] (403); staff outside the health chain get it on everything (R-21).
 */
class ExamOrderApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, document: String) = "${server()}/clinics/$clinicId/patients/${document.encodeURLPathPart()}/exam-orders"

    /** Every order, annulments included, oldest first. The server logs a READ (R-22). With [syncPull], a sync listing (A02, R-22). */
    suspend fun list(token: String, clinicId: Long, document: String, syncPull: Boolean = false): ApiResult<List<ExamOrder>> = apiCall {
        client.get(url(clinicId, document)) {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }

    /**
     * [ApiResult.Conflict]: someone already annulled it.
     * [syncedAt]: only for a desktop sync of the account's own record made on another server, its original time (R-11).
     */
    suspend fun create(token: String, clinicId: Long, document: String, order: ExamOrder, syncedAt: Long? = null): ApiResult<ExamOrder> = apiCall {
        client.post(url(clinicId, document)) {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(order)
        }
    }

    /** The order as PDF (R-40); the server logs a PRINT (R-22). */
    suspend fun pdf(token: String, clinicId: Long, document: String, id: Long): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/pdf") { bearerAuth(token) }
    }

    /**
     * Adds the scanned result; [ApiResult.Conflict] if it already has one or the order is annulled. [syncedAt] and
     * [ExamResult.uploadedBy]: only for a desktop sync of a result the account itself added on another server (R-11).
     */
    suspend fun attach(token: String, clinicId: Long, document: String, id: Long, result: ExamResult, syncedAt: Long? = null): ApiResult<ExamResult> = apiCall {
        client.post("${url(clinicId, document)}/$id/result") {
            bearerAuth(token)
            syncedAt?.let { header(SYNC_CREATED_AT_HEADER, it) }
            contentType(ContentType.Application.Json)
            setBody(result)
        }
    }

    /** The scanned result as stored (PNG, JPEG or PDF); the server logs a READ. With [syncPull], a sync copying it (A02, R-22). */
    suspend fun result(token: String, clinicId: Long, document: String, id: Long, syncPull: Boolean = false): ApiResult<ByteArray> = apiCall {
        client.get("${url(clinicId, document)}/$id/result") {
            bearerAuth(token)
            if (syncPull) header(SYNC_PULL_HEADER, "1")
        }
    }
}
