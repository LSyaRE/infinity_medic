package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.settings.normalizeServerUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerUrlTest {
    @Test
    fun normalizesAndRejects() {
        assertEquals("https://clinica.ec", normalizeServerUrl("  https://clinica.ec/ "))
        assertEquals("http://192.168.1.5:9090", normalizeServerUrl("http://192.168.1.5:9090"))
        assertNull(normalizeServerUrl("clinica.ec"))
        assertNull(normalizeServerUrl("https://"))
        assertNull(normalizeServerUrl("ftp://clinica.ec"))
        assertNull(normalizeServerUrl("https://clin ica.ec"))
    }
}
