package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.apiCall
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.AccessLogImport
import com.luminesway.infinityclinic.audit.AccessLogImported
import com.luminesway.infinityclinic.audit.AccessLogLine
import com.luminesway.infinityclinic.defaultHttpClient
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.incidents.Incident
import com.luminesway.infinityclinic.sync.NodeTelemetry
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*

class ClinicApi(
    /** Read on every call, so a change in Settings applies at once. Sync passes the remote server's. */
    private val server: () -> String = { currentServerUrl },
    private val client: HttpClient = defaultHttpClient,
) {
    private val baseUrl get() = server()

    suspend fun list(token: String): ApiResult<List<Clinic>> = apiCall {
        client.get("$baseUrl/clinics") { bearerAuth(token) }
    }

    /** Creates it when [clinic] has no id yet, otherwise updates it. */
    suspend fun save(token: String, clinic: Clinic): ApiResult<Clinic> = apiCall {
        val url = if (clinic.id == 0L) "$baseUrl/clinics" else "$baseUrl/clinics/${clinic.id}"
        client.request(url) {
            method = if (clinic.id == 0L) HttpMethod.Post else HttpMethod.Put
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(clinic)
        }
    }

    /** A13: the logo's bytes, which [list] leaves out (see [Clinic.logoHash]). [ApiResult.Failed] if it has none. */
    suspend fun logo(token: String, clinicId: Long): ApiResult<ByteArray> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/logo") { bearerAuth(token) }
    }

    /** A13: removes the logo (a null [Clinic.logo] on [save] keeps it). Administrator only. Answers with the clinic as stored. */
    suspend fun removeLogo(token: String, clinicId: Long): ApiResult<Clinic> = apiCall {
        client.delete("$baseUrl/clinics/$clinicId/logo") { bearerAuth(token) }
    }

    /**
     * Saves [clinic] as edited from [before] (A13): the logo goes only when it changed, and one removed in the form is
     * removed apart, since a null logo keeps the stored one.
     */
    suspend fun save(token: String, clinic: Clinic, before: Clinic): ApiResult<Clinic> {
        val saved = save(token, if (clinic.logo == before.logo) clinic.copy(logo = null) else clinic)
        if (saved !is ApiResult.Ok || before.logo == null || clinic.logo != null) return saved
        return removeLogo(token, saved.value.id)
    }

    /** Soft delete: the server keeps it, and [restore] undoes it. Answers with the clinic as it was. */
    suspend fun delete(token: String, id: Long): ApiResult<Clinic> = apiCall {
        client.delete("$baseUrl/clinics/$id") { bearerAuth(token) }
    }

    suspend fun restore(token: String, id: Long): ApiResult<Clinic> = apiCall {
        client.post("$baseUrl/clinics/$id/restore") { bearerAuth(token) }
    }

    /** The team the account may see: everyone for the administrator, their branch for a head. */
    suspend fun members(token: String, clinicId: Long): ApiResult<List<Member>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/members") { bearerAuth(token) }
    }

    /** [ApiResult.Conflict]: already in the clinic. [ApiResult.Rejected]: the administrator's own e-mail (the app checks the rest). */
    suspend fun addMember(token: String, clinicId: Long, member: Member): ApiResult<Member> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/members") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(member)
        }
    }

    /** Changes [member]'s role, branch and staff type (R-21); its e-mail picks who. [ApiResult.Rejected]: not the caller's to give. */
    suspend fun updateMember(token: String, clinicId: Long, member: Member): ApiResult<Member> = apiCall {
        client.put("$baseUrl/clinics/$clinicId/members/${member.email.encodeURLPathPart()}") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(member)
        }
    }

    /** R-25: breach notices for the clinic not yet acknowledged. Administrators only ([ApiResult.Rejected] otherwise). */
    suspend fun incidents(token: String, clinicId: Long): ApiResult<List<Incident>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/incidents") { bearerAuth(token) }
    }

    /** Records «Entendido» for [incidentId]; answers the notices still pending. */
    suspend fun acknowledgeIncident(token: String, clinicId: Long, incidentId: Long): ApiResult<List<Incident>> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/incidents/$incidentId/ack") { bearerAuth(token) }
    }

    /**
     * Who opened or changed which patient, newest first (R-22), one page: pass the last page's [AccessLog.nextBefore]
     * as [before] for the next, older one (F6). Administrator only; anyone else gets a failure.
     */
    suspend fun accessLog(token: String, clinicId: Long, before: Long? = null): ApiResult<AccessLog> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/access-log") { bearerAuth(token); before?.let { parameter("before", it) } }
    }

    /** R-22 (A04): this clinic's log lines after the one hashed [after], oldest first (administrator only). */
    suspend fun accessLogLines(token: String, clinicId: Long, after: String?): ApiResult<List<AccessLogLine>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/access-log/lines") { bearerAuth(token); after?.let { parameter("after", it) } }
    }

    /** R-22 (A04): uploads a batch of a desktop's log lines to the clinic on this server (administrator only). */
    suspend fun importAccessLog(token: String, clinicId: Long, batch: AccessLogImport): ApiResult<AccessLogImported> = apiCall {
        client.post("$baseUrl/clinics/$clinicId/access-log/import") { bearerAuth(token); contentType(ContentType.Application.Json); setBody(batch) }
    }

    /** R-33: every record of the clinic as a ZIP (see the LEEME.txt inside). Administrator only; logged as EXPORT. */
    suspend fun export(token: String, clinicId: Long): ApiResult<ByteArray> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/export") { bearerAuth(token) }
    }

    /**
     * R-33: erases the clinic and all its data for good. [ApiResult.Conflict]: no export since its last change or,
     * when the second value is true, a clinic that shares patients wrote records with this one's branches.
     * [ApiResult.Rejected]: [clinicName] isn't its name. Answers with the clinic as it was and the access-log lines
     * written after the export, which the caller must save for the clinic (C37, C20).
     */
    suspend fun terminate(token: String, clinicId: Long, clinicName: String): Pair<ApiResult<TerminationReceipt>, Boolean> {
        var sharedRecords = false
        val result = apiCall<TerminationReceipt> {
            client.post("$baseUrl/clinics/$clinicId/terminate") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(TerminateRequest(clinicName))
            }.also { if (it.status == HttpStatusCode.Conflict) sharedRecords = "SHARED_RECORDS" in it.bodyAsText() }
        }
        return result to sharedRecords
    }

    suspend fun removeMember(token: String, clinicId: Long, email: String): ApiResult<Member> = apiCall {
        client.delete("$baseUrl/clinics/$clinicId/members/${email.encodeURLPathPart()}") { bearerAuth(token) }
    }

    /** A12: reports this computer's health for [clinicId] (administrators only). True if the server took it (204). */
    suspend fun sendTelemetry(token: String, clinicId: Long, report: NodeTelemetry): Boolean =
        client.post("$baseUrl/clinics/$clinicId/telemetry") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(report)
        }.status == HttpStatusCode.NoContent

    /** A12: the latest report of each computer that syncs [clinicId] (administrators only). */
    suspend fun nodes(token: String, clinicId: Long): ApiResult<List<NodeTelemetry>> = apiCall {
        client.get("$baseUrl/clinics/$clinicId/nodes") { bearerAuth(token) }
    }
}
