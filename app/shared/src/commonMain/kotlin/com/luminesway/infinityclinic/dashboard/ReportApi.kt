package com.luminesway.infinityclinic.dashboard

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.reports.ClinicReport
import io.ktor.client.*
import io.ktor.client.request.*
import kotlinx.datetime.LocalDate

/**
 * F10: a clinic's report on the server the app points at. Only the administrator and branch heads get one; anyone
 * else gets [ApiResult.Rejected] (403, R-21), as does a bad range (400).
 */
class ReportApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    suspend fun report(token: String, clinicId: Long, from: LocalDate, to: LocalDate): ApiResult<ClinicReport> = apiCall {
        client.get("${server()}/clinics/$clinicId/reports") { bearerAuth(token); parameter("from", "$from"); parameter("to", "$to") }
    }

    /** The same report as CSV; the server logs it as an EXPORT of the clinic (R-22). */
    suspend fun csv(token: String, clinicId: Long, from: LocalDate, to: LocalDate): ApiResult<ByteArray> = apiCall {
        client.get("${server()}/clinics/$clinicId/reports.csv") { bearerAuth(token); parameter("from", "$from"); parameter("to", "$to") }
    }
}

/** The name the server gives the CSV (R-40: dates only, no identifier). */
internal fun reportFileName(from: LocalDate, to: LocalDate) = "reporte-$from-$to.csv"
