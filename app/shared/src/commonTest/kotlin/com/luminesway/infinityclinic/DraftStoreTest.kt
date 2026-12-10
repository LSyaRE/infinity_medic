package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.DraftStore
import com.luminesway.infinityclinic.sync.SyncStorage
import kotlin.test.*

/** H18: abandoned drafts (older than 7 days) are dropped on opening and never offered. */
class DraftStoreTest {
    private class Memory : SyncStorage {
        val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }

    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun oldDraftsAreDroppedOnOpeningAndOnRead() {
        val disk = Memory()
        var now = 10 * day
        val store = DraftStore(disk) { now }
        store.put("old", "{}", savedAt = 2 * day)
        store.put("new", "{}", savedAt = 9 * day)
        assertNull(store["old"]) // 8 days old
        assertNotNull(store["new"])
        now = 17 * day // a week and a day after "new"
        assertNull(store["new"])

        now = 10 * day
        val reopened = DraftStore(disk) { now }
        assertNotNull(reopened["new"])
        assertFalse("old" in disk.files.values.single()) // rewritten without it
    }
}
