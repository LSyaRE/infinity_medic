package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.base32Decode
import com.luminesway.infinityclinic.auth.base32Encode
import com.luminesway.infinityclinic.auth.otpauthUri
import com.luminesway.infinityclinic.auth.totpCode
import com.luminesway.infinityclinic.auth.totpStep
import com.luminesway.infinityclinic.auth.verifyTotp
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TotpTest {
    // RFC 6238 appendix B, SHA1 seed "12345678901234567890"
    private val secret = base32Encode("12345678901234567890".toByteArray())

    @Test fun base32RoundTrips() {
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", secret)
        assertContentEquals("12345678901234567890".toByteArray(), base32Decode(secret.lowercase()))
    }

    @Test fun matchesRfc6238Vectors() {
        assertEquals("94287082", totpCode(secret, totpStep(59_000), digits = 8))
        assertEquals("07081804", totpCode(secret, totpStep(1_111_111_109_000), digits = 8))
        assertEquals("081804", totpCode(secret, totpStep(1_111_111_109_000)))
    }

    @Test fun acceptsOneStepOfDriftOnly() {
        val now = 1_111_111_109_000
        val step = totpStep(now)
        assertEquals(step - 1, verifyTotp(secret, totpCode(secret, step - 1), now, lastStep = null))
        assertEquals(step + 1, verifyTotp(secret, totpCode(secret, step + 1), now, lastStep = null))
        assertNull(verifyTotp(secret, totpCode(secret, step - 2), now, lastStep = null))
    }

    @Test fun aStepAlreadyUsedIsRefused() {
        val now = 1_111_111_109_000
        val step = totpStep(now)
        assertNull(verifyTotp(secret, totpCode(secret, step), now, lastStep = step))
    }

    @Test fun uriCarriesIssuerAndParameters() {
        val uri = otpauthUri("ana@clinica.com", "ABC")
        assertTrue(uri.startsWith("otpauth://totp/Infinity%20Clinic:ana%40clinica.com?secret=ABC"))
        assertContains(uri, "issuer=Infinity%20Clinic")
        assertContains(uri, "period=30")
    }
}
