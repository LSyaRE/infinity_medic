package com.luminesway.infinityclinic.medications

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*

/**
 * A clinic's medication catalog. Any member lists it; creating and editing need a prescriber or the administrator
 * ([editsMedications]), else [ApiResult.Rejected] (403).
 */
class MedicationApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long) = "${server()}/clinics/$clinicId/medications"

    /** By generic or brand name when [query] is given; hidden entries only with [includeHidden]. */
    suspend fun list(token: String, clinicId: Long, query: String? = null, includeHidden: Boolean = false): ApiResult<List<Medication>> = apiCall {
        client.get(url(clinicId)) {
            bearerAuth(token)
            query?.let { parameter("q", it) }
            if (includeHidden) parameter("hidden", true)
        }
    }

    /** [ApiResult.Conflict]: the same medicine is already visible in the catalog, or the uid belongs to another clinic. */
    suspend fun create(token: String, clinicId: Long, m: Medication): ApiResult<Medication> = apiCall {
        client.post(url(clinicId)) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(m)
        }
    }

    /** Stores [m]'s fields and [Medication.hidden] on the entry [Medication.id]. */
    suspend fun update(token: String, clinicId: Long, m: Medication): ApiResult<Medication> = apiCall {
        client.put("${url(clinicId)}/${m.id}") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(m)
        }
    }
}
