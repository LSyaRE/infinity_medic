package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.currentServerUrl
import io.ktor.client.*
import io.ktor.client.request.*
import com.luminesway.infinityclinic.patients.SYNC_EDITED_AT_HEADER
import com.luminesway.infinityclinic.patients.SYNC_EDITED_BY_HEADER
import io.ktor.http.*

/** Patients of one clinic (plus those of the account's other sharing clinics, if it shares). */
class PatientApi(
    /** Read on every call, so a change in Settings applies at once. Sync passes the remote server's. */
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private val baseUrl get() = server()

    /**
     * The patient list, in list view: no clinical data, no catastrophic names (R-08, R-21); the server logs a LIST
     * (R-22). [full] is for sync only: whole records, a member's own branch only, one SYNC_PULL a day (F1 T5).
     */
    suspend fun list(token: String, clinicId: Long, full: Boolean = false): ApiResult<List<PatientSummary>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/patients") {
            bearerAuth(token)
            if (full) parameter("full", "1")
        }
    }

    /** Opens one patient's record; the server logs it as a READ (R-22). Call it when the record is shown, not for lists. */
    suspend fun get(token: String, clinicId: Long, document: String): ApiResult<PatientSummary> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}") { bearerAuth(token) }
    }

    /** With [syncCopy], a copy of a patient that exists on another server ([SYNC_COPY_HEADER], R-06). */
    suspend fun create(token: String, clinicId: Long, patient: PatientSummary, syncCopy: Boolean = false): ApiResult<PatientSummary> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/patients") {
            bearerAuth(token)
            if (syncCopy) header(SYNC_COPY_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(patient)
        }
    }

    /**
     * Replaces its details; the server keeps the version it replaces (R-12). The branch doesn't change. A16 (R-02):
     * [document] is the one it has now; a different [PatientSummary.document] corrects it ([ApiResult.Conflict] if
     * another patient ever had it). [edited]: who and when made the edit on the other server; only sync passes it
     * (A10, R-11).
     */
    suspend fun update(
        token: String, clinicId: Long, patient: PatientSummary, document: String = patient.document, edited: Pair<String, Long>? = null,
    ): ApiResult<PatientSummary> = apiCall {
        client.put("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}") {
            bearerAuth(token)
            edited?.let { (by, at) ->
                header(SYNC_EDITED_BY_HEADER, by)
                header(SYNC_EDITED_AT_HEADER, at.toString())
            }
            contentType(ContentType.Application.Json)
            setBody(patient)
        }
    }

    /** R-41: the patient's data as JSON ([com.luminesway.infinityclinic.clinics.ExportedPatientRecord]); health chain only, logged as EXPORT. */
    suspend fun export(token: String, clinicId: Long, document: String): ApiResult<ByteArray> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/export") { bearerAuth(token) }
    }

    /** Soft delete of a patient of [clinicId] (its own, not a shared one); [restore] undoes it. */
    suspend fun delete(token: String, clinicId: Long, document: String): ApiResult<PatientSummary> = apiCall {
        client.delete("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}") { bearerAuth(token) }
    }

    /** R-40: the patient's clinical history as PDF. Health staff only (R-21); the server logs it as a PRINT (R-22). */
    suspend fun historyPdf(token: String, clinicId: Long, document: String): ApiResult<ByteArray> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/pdf") { bearerAuth(token) }
    }

    /** R-08: the patient, to show the name its list hides; the server logs it as REVEAL_NAME (R-22). */
    suspend fun revealName(token: String, clinicId: Long, document: String): ApiResult<PatientSummary> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/reveal-name") { bearerAuth(token) }
    }

    /**
     * R-32: answers the patient's data erasure request: the server erases their contact, also from old versions, keeps
     * identification and clinical data, and logs it (R-22). Administrator only (otherwise [ApiResult.Rejected]); not undoable.
     */
    suspend fun eraseContact(token: String, clinicId: Long, document: String): ApiResult<PatientSummary> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/erase-contact") { bearerAuth(token) }
    }

    /** R-12: the patient's replaced versions, newest first, with who replaced them; the server logs it as a READ (R-22). */
    suspend fun versions(token: String, clinicId: Long, document: String): ApiResult<List<PatientVersion>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/versions") { bearerAuth(token) }
    }

    suspend fun restore(token: String, clinicId: Long, document: String): ApiResult<PatientSummary> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/patients/${document.encodeURLPathPart()}/restore") { bearerAuth(token) }
    }
}
