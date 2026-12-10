package com.luminesway.infinityclinic

import kotlin.test.Test
import kotlin.test.assertEquals

class VersionTest {
    @Test fun unknownKeysAreSkipped() {
        val h = WireJson.decodeFromString<HealthResponse>("""{"service":"infinity-clinic","futureField":1}""")
        assertEquals(SERVICE_NAME, h.service)
    }
}
