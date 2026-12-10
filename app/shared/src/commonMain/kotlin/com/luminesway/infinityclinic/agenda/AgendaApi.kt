package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.defaultHttpClient
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.datetime.LocalDate

/**
 * F8: the agenda of a clinic on the server the app points at. Not synced between desktop and central (see SyncEngine):
 * an offline booking could double-book a slot nobody could resolve without calling the patient.
 * [ApiResult.Conflict] on [book] and [reschedule]: someone took that slot first. [ApiResult.Rejected]: not allowed
 * (R-21) or the data doesn't fit (out of hours, a final status…).
 */
class AgendaApi(
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private fun url(clinicId: Long, path: String) = "${server()}/clinics/$clinicId/$path"

    /** The appointments the account may see; with [document] (a patient's section) the server logs a READ (R-22) and the dates are optional. */
    suspend fun appointments(
        token: String, clinicId: Long, from: LocalDate?, to: LocalDate?, professional: String? = null, document: String? = null,
    ): ApiResult<List<Appointment>> = apiCall {
        client.get(url(clinicId, "appointments")) {
            bearerAuth(token)
            from?.let { parameter("from", it.toString()) }
            to?.let { parameter("to", it.toString()) }
            professional?.let { parameter("professional", it) }
            document?.let { parameter("document", it) }
        }
    }

    suspend fun availability(token: String, clinicId: Long, professional: String, branchId: Long, date: LocalDate): ApiResult<List<Slot>> = apiCall {
        client.get(url(clinicId, "availability")) {
            bearerAuth(token)
            parameter("professional", professional)
            parameter("branchId", branchId)
            parameter("date", date.toString())
        }
    }

    suspend fun book(token: String, clinicId: Long, a: Appointment): ApiResult<Appointment> = apiCall {
        client.post(url(clinicId, "appointments")) { bearerAuth(token); contentType(ContentType.Application.Json); setBody(a) }
    }

    suspend fun change(token: String, clinicId: Long, id: Long, c: StatusChange): ApiResult<Appointment> = apiCall {
        client.post(url(clinicId, "appointments/$id/status")) { bearerAuth(token); contentType(ContentType.Application.Json); setBody(c) }
    }

    suspend fun reschedule(token: String, clinicId: Long, id: Long, r: Reschedule): ApiResult<Appointment> = apiCall {
        client.post(url(clinicId, "appointments/$id/reschedule")) { bearerAuth(token); contentType(ContentType.Application.Json); setBody(r) }
    }

    suspend fun events(token: String, clinicId: Long, id: Long): ApiResult<List<AppointmentEvent>> = apiCall {
        client.get(url(clinicId, "appointments/$id/events")) { bearerAuth(token) }
    }

    /** Everyone who has an agenda in the clinic, with their hours and blocks. */
    suspend fun schedules(token: String, clinicId: Long): ApiResult<List<ProfessionalSchedule>> = apiCall {
        client.get(url(clinicId, "schedules")) { bearerAuth(token) }
    }

    suspend fun saveSchedule(token: String, clinicId: Long, s: ProfessionalSchedule): ApiResult<ProfessionalSchedule> = apiCall {
        client.put(url(clinicId, "schedules/${s.email.encodeURLPathPart()}")) { bearerAuth(token); contentType(ContentType.Application.Json); setBody(s) }
    }

    suspend fun specialties(token: String, clinicId: Long): ApiResult<List<Specialty>> = apiCall {
        client.get(url(clinicId, "specialties")) { bearerAuth(token) }
    }

    /** Administrator only. */
    suspend fun addSpecialty(token: String, clinicId: Long, s: Specialty): ApiResult<Specialty> = apiCall {
        client.post(url(clinicId, "specialties")) { bearerAuth(token); contentType(ContentType.Application.Json); setBody(s) }
    }

    /** Administrator only; soft on the server. Answers with the specialties left. */
    suspend fun removeSpecialty(token: String, clinicId: Long, id: Long): ApiResult<List<Specialty>> = apiCall {
        client.delete(url(clinicId, "specialties/$id")) { bearerAuth(token) }
    }
}
