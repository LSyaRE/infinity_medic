package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.MfaLogin
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F4, R-24: sign-in in two steps, password then a TOTP or recovery code. */
class MfaLoginTest {
    @Test fun loginAsksForTheSecondStep() = testApplication {
        application { module(testDatabase()) }
        val (_, secret) = signUpWithMfa("ana@clinica.com")
        val first = jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).body<AuthResponse>()
        assertEquals("", first.token)
        val challenge = assertNotNull(first.mfaChallenge)
        val second = jsonClient().postJson("/auth/mfa", MfaLogin(challenge, currentCode(secret, 1))).body<AuthResponse>()
        assertTrue(second.token.isNotEmpty())
        assertNull(second.mfaChallenge)
        assertEquals(HttpStatusCode.OK, clientWith(second.token).get("/auth/me").status)
    }

    // Adapted from the plan: enrollment spends the current step, so the code tried here is the next one.
    @Test fun aCodeWorksOnce() = testApplication {
        application { module(testDatabase()) }
        val (_, secret) = signUpWithMfa("ana@clinica.com")
        val code = currentCode(secret, 1)
        assertEquals(HttpStatusCode.OK, jsonClient().postJson("/auth/mfa", MfaLogin(challengeFor("ana@clinica.com"), code)).status)
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().postJson("/auth/mfa", MfaLogin(challengeFor("ana@clinica.com"), code)).status)
    }

    @Test fun theEnrollmentCodeCannotSignIn() = testApplication {
        application { module(testDatabase()) }
        val (_, secret) = signUpWithMfa("ana@clinica.com")
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().postJson("/auth/mfa", MfaLogin(challengeFor("ana@clinica.com"), currentCode(secret))).status)
    }

    @Test fun recoveryCodeIsSingleUse() = testApplication {
        application { module(testDatabase()) }
        val (_, _, codes) = signUpWithMfa("ana@clinica.com")
        assertEquals(HttpStatusCode.OK, jsonClient().postJson("/auth/mfa", MfaLogin(challengeFor("ana@clinica.com"), codes.first().uppercase())).status)
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().postJson("/auth/mfa", MfaLogin(challengeFor("ana@clinica.com"), codes.first())).status)
    }

    @Test fun aChallengeDiesAfterFiveWrongCodes() = testApplication {
        application { module(testDatabase()) }
        val (_, secret) = signUpWithMfa("ana@clinica.com")
        val challenge = challengeFor("ana@clinica.com")
        repeat(5) { jsonClient().postJson("/auth/mfa", MfaLogin(challenge, "000000")) }
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().postJson("/auth/mfa", MfaLogin(challenge, currentCode(secret, 1))).status)
        // And the pair is locked like after five wrong passwords.
        assertEquals(HttpStatusCode.TooManyRequests, jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).status)
    }
}
