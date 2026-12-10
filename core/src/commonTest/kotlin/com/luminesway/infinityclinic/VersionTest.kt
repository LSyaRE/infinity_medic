package com.luminesway.infinityclinic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionTest {
    @Test fun unknownKeysAreSkipped() {
        val h = WireJson.decodeFromString<HealthResponse>("""{"service":"infinity-clinic","futureField":1}""")
        assertEquals(SERVICE_NAME, h.service)
    }

    @Test fun versionsCompareByNumbers() {
        assertTrue(isAtLeast("1.2.10", "1.2.9"))
        assertTrue(isAtLeast("2.0.0", "1.99.99"))
        assertTrue(isAtLeast("1.0.0", "1.0.0"))
        assertFalse(isAtLeast("0.9.0", "1.0.0"))
        assertFalse(isAtLeast("garbage", "1.0.0"))
        assertFalse(isAtLeast("1.0", "1.0.0")) // exactly three numbers
    }

    @Test fun appVersionIsWellFormed() = assertTrue(isAtLeast(APP_VERSION, MIN_CLIENT_VERSION))
}
