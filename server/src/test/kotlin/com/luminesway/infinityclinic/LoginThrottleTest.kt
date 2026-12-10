package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.LoginThrottle
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes

class LoginThrottleTest {
    private var clock = 0L
    private val throttle = LoginThrottle { clock }

    @Test
    fun fiveFailuresLockForFifteenMinutes() {
        repeat(5) { throttle.recordFailure("ana@clinica.com", "1.2.3.4") }
        assertTrue(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
        clock += 15.minutes.inWholeMilliseconds + 1
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
    }

    @Test
    fun lockoutIsPerEmailAndAddress() {
        repeat(5) { throttle.recordFailure("ana@clinica.com", "6.6.6.6") }
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
        assertFalse(throttle.isLocked("luis@clinica.com", "6.6.6.6"))
    }

    @Test
    fun failuresOutsideTheWindowDontCount() {
        repeat(4) { throttle.recordFailure("ana@clinica.com", "1.2.3.4") }
        clock += 16.minutes.inWholeMilliseconds
        throttle.recordFailure("ana@clinica.com", "1.2.3.4")
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
    }

    @Test
    fun successClearsTheFailures() {
        repeat(4) { throttle.recordFailure("ana@clinica.com", "1.2.3.4") }
        throttle.recordSuccess("ana@clinica.com", "1.2.3.4")
        throttle.recordFailure("ana@clinica.com", "1.2.3.4")
        assertFalse(throttle.isLocked("ana@clinica.com", "1.2.3.4"))
    }

    @Test
    fun lockedLoginAnswers429EvenWithTheRightPassword() = testApplication {
        application { module(testDatabase()) }
        val client = jsonClient()
        client.postJson("/auth/register", Credentials("ana@clinica.com", TEST_PASSWORD))
        repeat(5) { assertEquals(HttpStatusCode.Unauthorized, client.postJson("/auth/login", Credentials("ana@clinica.com", "incorrecta")).status) }
        assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).status)
        // The e-mail is normalized first: changing its case is not a fresh counter.
        assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/auth/login", Credentials("Ana@Clinica.com", TEST_PASSWORD)).status)
    }

    @Test
    fun eleventhRegistrationFromOneAddressIn1HourIs429() {
        repeat(10) { assertTrue(throttle.mayRegister("1.2.3.4")); throttle.recordRegistration("1.2.3.4") }
        assertFalse(throttle.mayRegister("1.2.3.4"))
        assertTrue(throttle.mayRegister("5.6.7.8"))
        clock += 61.minutes.inWholeMilliseconds
        assertTrue(throttle.mayRegister("1.2.3.4"))
    }

    @Test
    fun registrationRouteCountsOnlyCreatedAccounts() = testApplication {
        application { module(testDatabase()) }
        val client = jsonClient()
        // Desktop sync registers on every pass and signs in on 409: a taken e-mail must not use up the quota.
        client.postJson("/auth/register", Credentials("u0@clinica.com", TEST_PASSWORD))
        repeat(12) { assertEquals(HttpStatusCode.Conflict, client.postJson("/auth/register", Credentials("u0@clinica.com", TEST_PASSWORD)).status) }
        (1..9).forEach { assertEquals(HttpStatusCode.Created, client.postJson("/auth/register", Credentials("u$it@clinica.com", TEST_PASSWORD)).status) }
        assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/auth/register", Credentials("u10@clinica.com", TEST_PASSWORD)).status)
    }
}
