package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.MfaCode
import com.luminesway.infinityclinic.auth.MfaConfirmation
import com.luminesway.infinityclinic.auth.MfaSetup
import com.luminesway.infinityclinic.auth.RecoveryCodes
import com.luminesway.infinityclinic.auth.UserResponse
import com.luminesway.infinityclinic.auth.isRecoveryShape
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** F4, R-24: enrolling, removing and renewing the second factor of an account. */
class MfaEnrollmentTest {
    @Test fun enableShowsTenCodesOnceAndMeSaysEnabled() = testApplication {
        application { module(testDatabase()) }
        val ana = signUp("ana@clinica.com")
        val setup = ana.post("/auth/mfa/setup").body<MfaSetup>()
        assertTrue(setup.otpauthUri.startsWith("otpauth://totp/"))
        val wrong = ana.postJson("/auth/mfa/enable", MfaCode("000000"))
        assertEquals(HttpStatusCode.BadRequest, wrong.status)
        val codes = ana.postJson("/auth/mfa/enable", MfaCode(currentCode(setup.secret))).body<RecoveryCodes>()
        assertEquals(10, codes.codes.size)
        assertTrue(codes.codes.all(::isRecoveryShape))
        assertTrue(ana.get("/auth/me").body<UserResponse>().mfaEnabled)
        assertEquals(HttpStatusCode.Conflict, ana.post("/auth/mfa/setup").status)
    }

    @Test fun enablingEndsOtherSessions() = testApplication {
        application { module(testDatabase()) }
        val laptop = signUp("ana@clinica.com")
        val phone = clientWith(jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD)).body<AuthResponse>().token)
        enrollMfa(phone)
        assertEquals(HttpStatusCode.Unauthorized, laptop.get("/auth/me").status)
        assertEquals(HttpStatusCode.OK, phone.get("/auth/me").status)
    }

    @Test fun disablingNeedsPasswordAndCode() = testApplication {
        application { module(testDatabase()) }
        val (ana, secret) = signUpWithMfa("ana@clinica.com")
        assertEquals(HttpStatusCode.Forbidden, ana.postJson("/auth/mfa/disable", MfaConfirmation("mala", currentCode(secret, 1))).status)
        assertEquals(HttpStatusCode.NoContent, ana.postJson("/auth/mfa/disable", MfaConfirmation(TEST_PASSWORD, currentCode(secret, 1))).status)
        assertFalse(ana.get("/auth/me").body<UserResponse>().mfaEnabled)
    }

    @Test fun renewingVoidsTheOldCodes() = testApplication {
        application { module(testDatabase()) }
        val (ana, _, old) = signUpWithMfa("ana@clinica.com")
        val fresh = ana.postJson("/auth/mfa/recovery-codes", MfaConfirmation(TEST_PASSWORD, old[0])).body<RecoveryCodes>()
        assertEquals(10, fresh.codes.size)
        assertEquals(HttpStatusCode.Forbidden, ana.postJson("/auth/mfa/recovery-codes", MfaConfirmation(TEST_PASSWORD, old[1])).status)
    }
}
