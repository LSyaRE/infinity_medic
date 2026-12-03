package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.Sex
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.*

/** R-22: opening a record and every write leave a line; altering a line is detected. */
class AccessLogTest {
    private suspend fun ApplicationTestBuilder.signUp(email: String): HttpClient {
        val client = createClient { install(ContentNegotiation) { json() } }
        val token = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(Credentials(email, "secreto123"))
        }.body<AuthResponse>().token
        return createClient {
            install(ContentNegotiation) { json() }
            defaultRequest { bearerAuth(token) }
        }
    }

    @Test
    fun openingARecordAndWritesAreLoggedAndTamperingIsDetected() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        val ana = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE)
        doc.post("/clinics/${clinic.id}/patients") { contentType(ContentType.Application.Json); setBody(ana) }
        doc.get("/clinics/${clinic.id}/patients") // the list is not a read of a record

        val opened = doc.get("/clinics/${clinic.id}/patients/1700000001")
        assertEquals(HttpStatusCode.OK, opened.status)
        assertEquals("Torres Ana", opened.body<PatientSummary>().fullName)
        assertEquals(HttpStatusCode.NotFound, doc.get("/clinics/${clinic.id}/patients/nadie").status)
        doc.delete("/clinics/${clinic.id}/patients/1700000001")
        doc.post("/clinics/${clinic.id}/patients/1700000001/restore")

        val log = doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>()
        assertTrue(log.intact)
        assertEquals(
            listOf(AccessAction.RESTORE, AccessAction.DELETE, AccessAction.READ, AccessAction.CREATE),
            log.entries.map { it.action },
        )
        assertTrue(log.entries.all { it.email == "doc@clinica.com" && it.document == "1700000001" && it.clinicId == clinic.id })
        // Another account isn't the clinic's administrator.
        assertEquals(HttpStatusCode.NotFound, signUp("otro@clinica.com").get("/clinics/${clinic.id}/access-log").status)

        assertTrue(verifyAccessLog(db))
        transaction(db) { exec("UPDATE access_log SET email = 'nadie@clinica.com' WHERE action = 'READ'") }
        assertFalse(verifyAccessLog(db))
        assertFalse(doc.get("/clinics/${clinic.id}/access-log").body<AccessLog>().intact)
    }

    @Test
    fun removingALineBreaksTheChain() = testApplication {
        val db = testDatabase()
        application { module(db) }
        val doc = signUp("doc@clinica.com")
        val clinic = doc.post("/clinics") { contentType(ContentType.Application.Json); setBody(Clinic(name = "Norte")) }.body<Clinic>()
        doc.post("/clinics/${clinic.id}/patients") {
            contentType(ContentType.Application.Json)
            setBody(PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE))
        }
        repeat(2) { doc.get("/clinics/${clinic.id}/patients/1700000001") }
        assertTrue(verifyAccessLog(db))
        transaction(db) { exec("DELETE FROM access_log WHERE id = 2") }
        assertFalse(verifyAccessLog(db))
    }
}
