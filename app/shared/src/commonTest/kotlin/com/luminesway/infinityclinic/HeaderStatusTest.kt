package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.HeaderStatus
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.headerStatus
import kotlin.test.*

/** H6: the header's one status, most urgent first. */
class HeaderStatusTest {
    @Test
    fun withoutSyncOnlyTheServerCounts() {
        assertNull(headerStatus(outdated = false, serverUp = true, sync = false))
        assertNull(headerStatus(outdated = false, serverUp = null, sync = false))
        assertEquals(HeaderStatus.SERVER_DOWN, headerStatus(outdated = false, serverUp = false, sync = false))
        assertEquals(HeaderStatus.OUTDATED, headerStatus(outdated = true, serverUp = false, sync = true, connected = true))
    }

    @Test
    fun syncStatesInOrder() {
        fun s(connected: Boolean = true, running: Boolean = false, error: SyncError? = null, conflicts: Int = 0, pending: Int = 0) =
            headerStatus(false, true, true, connected, running, error, conflicts, pending)
        assertEquals(HeaderStatus.CONNECT, s(connected = false)) // after a restart: the session lives in memory
        assertEquals(HeaderStatus.CONNECT, s(error = SyncError.REMOTE_SESSION))
        assertEquals(HeaderStatus.SYNCING, s(running = true, conflicts = 2))
        assertEquals(HeaderStatus.OFFLINE, s(error = SyncError.NETWORK, conflicts = 2))
        assertEquals(HeaderStatus.CONFLICTS, s(conflicts = 2, error = SyncError.REJECTED))
        assertEquals(HeaderStatus.FAILED, s(error = SyncError.REJECTED, pending = 1))
        assertEquals(HeaderStatus.PENDING, s(pending = 1))
        assertEquals(HeaderStatus.SYNCED, s())
    }

    /** P11: only these are announced; syncing, synced, pending and «Conectar» stay quiet. */
    @Test
    fun onlyProblemsAreAnnounced() {
        assertEquals(
            setOf(HeaderStatus.OUTDATED, HeaderStatus.SERVER_DOWN, HeaderStatus.OFFLINE, HeaderStatus.CONFLICTS, HeaderStatus.FAILED),
            HeaderStatus.entries.filter { it.problem }.toSet(),
        )
    }
}
