package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.SyncController
import com.luminesway.infinityclinic.sync.SyncStorage
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R-26: when the central server doesn't answer, the header must say the app works without it. */
class SyncOfflineTest {
    private val storage = object : SyncStorage {
        override fun read(name: String): String? = null
        override fun write(name: String, text: String) {}
    }

    @Test
    fun unreachableCentralServerMarksOffline() = runBlocking {
        val closedPort = ServerSocket(0).use { it.localPort }
        val sync = SyncController(storage, "http://127.0.0.1:$closedPort", "a@b.ec", "local")
        assertFalse(sync.offline)
        assertFalse(sync.connect("secret"))
        assertTrue(sync.offline)
    }
}
