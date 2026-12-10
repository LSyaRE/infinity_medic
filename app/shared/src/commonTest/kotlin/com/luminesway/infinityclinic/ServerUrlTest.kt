package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.settings.isAllowedServerUrl
import com.luminesway.infinityclinic.settings.normalizeServerUrl
import com.luminesway.infinityclinic.sync.SyncEngine
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.SyncFailure
import com.luminesway.infinityclinic.sync.SyncState
import com.luminesway.infinityclinic.sync.requireAllowedServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerUrlTest {
    /** F2 T6: a release built with -Pclinic.serverUrl goes to that server; a dev build to the platform's local one. */
    @Test
    fun builtUrlWinsOverPlatformFallback() {
        assertEquals("https://api.clinica.ec", defaultServerUrl("https://api.clinica.ec", "http://localhost:9090"))
        assertEquals("http://localhost:9090", defaultServerUrl("", "http://localhost:9090"))
    }

    @Test
    fun normalizesAndRejects() {
        assertEquals("https://clinica.ec", normalizeServerUrl("  https://clinica.ec/ "))
        assertEquals("http://192.168.1.5:9090", normalizeServerUrl("http://192.168.1.5:9090"))
        assertNull(normalizeServerUrl("clinica.ec"))
        assertNull(normalizeServerUrl("https://"))
        assertNull(normalizeServerUrl("ftp://clinica.ec"))
        assertNull(normalizeServerUrl("https://clin ica.ec"))
    }

    /** R-23: https anywhere, plain http only to this computer or the Android emulator's view of it. */
    @Test
    fun allowsHttpOnlyToThisComputer() {
        listOf(
            "https://clinica.ec", "https://192.168.1.5:9090/", "http://localhost:9090", "http://127.0.0.1",
            "http://10.0.2.2:9090", "http://LOCALHOST:9090/api",
        ).forEach { assertTrue(isAllowedServerUrl(it), it) }
        listOf(
            "http://clinica.ec", "http://192.168.1.5:9090", "http://localhost.evil.com", "http://localhost:@evil.com",
            "http://localhost@evil.com", "clinica.ec", "",
        ).forEach { assertFalse(isAllowedServerUrl(it), it) }
    }

    /** Sync (connect and every pass) stops with [SyncError.INSECURE] before sending anything over remote http. */
    @Test
    fun syncRefusesRemoteHttp() {
        assertEquals(SyncError.INSECURE, assertFailsWith<SyncFailure> { requireAllowedServer("http://clinica.ec") }.error)
        assertEquals(SyncError.INSECURE, assertFailsWith<SyncFailure> { SyncEngine("http://clinica.ec", "l", "r", SyncState()) }.error)
        requireAllowedServer("https://clinica.ec")
    }
}
