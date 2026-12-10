package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.consultations.MAX_CONSENT_ATTACHMENT_BYTES
import com.luminesway.infinityclinic.incidents.OPERATOR_TOKEN_HEADER
import com.luminesway.infinityclinic.patients.SYNC_COPY_HEADER
import com.luminesway.infinityclinic.patients.Sex
import com.luminesway.infinityclinic.patients.PatientSummary
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObservabilityTest {
    @Test
    fun anOversizedBodyIsRefusedBeforeItIsRead() = testApplication {
        application { module(testDatabase()) }
        val response = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("x".repeat((MAX_REQUEST_BYTES + 1).toInt()))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
    }

    @Test
    fun aFiveMegabyteConsentScanStillFits() {
        // Base64 grows the scan by 4/3, plus the JSON around it.
        assertTrue(MAX_CONSENT_ATTACHMENT_BYTES.toLong() * 4 / 3 + 64 * 1024 < MAX_REQUEST_BYTES)
    }

    @Test
    fun patientDocumentsNeverReachTheLog() {
        assertEquals("/clinics/3/patients/*", redactedPath("/clinics/3/patients/1712345678"))
        assertEquals("/clinics/3/patients/*/consultations", redactedPath("/clinics/3/patients/1712345678/consultations"))
        assertEquals("/clinics/3/patients", redactedPath("/clinics/3/patients"))
        assertEquals("/auth/login", redactedPath("/auth/login"))
    }

    @Test
    fun memberEmailsNeverReachTheLog() {
        assertEquals("/clinics/3/members/*", redactedPath("/clinics/3/members/ana@clinica.com"))
        assertEquals("/clinics/3/members/*", redactedPath("/clinics/3/members/ana%40clinica.com"))
        assertEquals("/clinics/3/members", redactedPath("/clinics/3/members"))
    }

    @Test
    fun sqlIsNotLoggedByDefault() {
        assertFalse(LoggerFactory.getLogger("Exposed").isDebugEnabled)
        assertFalse(LoggerFactory.getLogger("ROOT").isTraceEnabled)
    }

    @Test
    fun anUnexpectedErrorAnswers500WithoutDetails() = testApplication {
        application {
            installObservability()
            routing { get("/boom") { error("secret 1712345678") } }
        }
        val response = client.get("/boom")
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertFalse("1712345678" in response.bodyAsText())
    }

    @Test
    fun aFailedPatientCallLogsNoDocument() {
        val logged = captureLogs {
            testApplication {
                application {
                    installObservability()
                    routing { get("/clinics/{id}/patients/{document}") { error("boom ${call.parameters["document"]}") } }
                }
                assertEquals(HttpStatusCode.InternalServerError, client.get("/clinics/1/patients/1712345678?q=Torres").status)
            }
        }
        assertTrue("/clinics/1/patients/*" in logged, logged) // something was logged, redacted
        assertFalse("1712345678" in logged, logged)
        assertFalse("Torres" in logged, logged)
        assertTrue("IllegalStateException" in logged, logged) // the type stays, for whoever is on call
    }

    @Test
    fun callLogKeepsQueryAndHeadersOut() {
        val logged = captureLogs {
            testApplication {
                application { module(testDatabase()) }
                client.get("/clinics/1/patients?full=1&q=1712345678") {
                    bearerAuth("token-secreto"); header(OPERATOR_TOKEN_HEADER, "op-secreto"); header(SYNC_COPY_HEADER, "1")
                }
            }
        }
        assertTrue("/clinics/1/patients" in logged, logged)
        for (secret in listOf("1712345678", "full=1", "token-secreto", "op-secreto", SYNC_COPY_HEADER)) assertFalse(secret in logged, secret)
    }

    @Test
    fun aFailedStatementDoesNotLogItsValues() {
        val db = testDatabase()
        var second: Result<Unit>? = null
        val logged = captureLogs {
            repeat(2) { second = runCatching { transaction(db) { exec("INSERT INTO users (email, password_hash) VALUES ('1712345678@x.ec', 'h')") } } } // e-mail is the key: the second insert fails
        }
        assertTrue(second!!.isFailure)
        assertFalse("1712345678" in logged, logged)
    }

    @Test
    fun creatingAndOpeningAPatientLogsNothingIdentifying() {
        val logged = captureLogs {
            testApplication {
                application { module(testDatabase()) }
                val doc = signUp("doc@clinica.com")
                val clinic = doc.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1")))).body<Clinic>()
                val created = doc.postJson("/clinics/${clinic.id}/patients", PatientSummary(firstSurname = "Torres", firstName = "Luisa", document = "1700000001", birthDate = LocalDate(1990, 1, 1), sex = Sex.FEMALE, branchId = clinic.branches.single().id)).status
                assertEquals(HttpStatusCode.Created, created)
                assertEquals(HttpStatusCode.OK, doc.get("/clinics/${clinic.id}/patients/1700000001").status)
                doc.delete("/clinics/${clinic.id}/members/ana@clinica.com")
            }
        }
        for (secret in listOf("1700000001", "Torres", "Luisa", "doc@clinica.com", "ana@clinica.com")) assertFalse(secret in logged, secret)
    }
}

/** Everything logged (at the configured levels) while [block] runs, messages and stack traces included. */
private fun captureLogs(block: () -> Unit): String {
    val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as ch.qos.logback.classic.Logger
    val appender = ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>().apply { start() }
    root.addAppender(appender)
    try { block() } finally { root.detachAppender(appender) }
    return appender.list.joinToString("\n") { e ->
        e.formattedMessage + (e.throwableProxy?.let { "\n" + ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(it) } ?: "")
    }
}
