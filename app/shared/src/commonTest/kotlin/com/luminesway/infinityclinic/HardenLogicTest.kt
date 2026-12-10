package com.luminesway.infinityclinic

import androidx.compose.ui.input.key.Key
import com.luminesway.infinityclinic.consultations.DraftStore
import com.luminesway.infinityclinic.consultations.draftKey
import com.luminesway.infinityclinic.patients.DeskShortcut
import com.luminesway.infinityclinic.patients.deskShortcut
import com.luminesway.infinityclinic.sync.SyncStorage
import com.luminesway.infinityclinic.ui.typedDateValid
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure decisions behind harden batch 1: shortcuts (H1), server notices (H7), typed dates (H11), drafts (H16). */
class HardenLogicTest {
    @Test
    fun printableShortcutsAreTypedWhileAFieldHasFocus() {
        assertNull(deskShortcut(Key.Slash, '/'.code, command = false, childFocused = true))
        assertNull(deskShortcut(Key.Slash, '?'.code, command = false, childFocused = true))
        assertEquals(DeskShortcut.SEARCH, deskShortcut(Key.Slash, '/'.code, command = false, childFocused = false))
        assertEquals(DeskShortcut.SHORTCUTS, deskShortcut(Key.Slash, '?'.code, command = false, childFocused = false))
    }

    @Test
    fun commandShortcutsAndF1WorkEverywhere() {
        assertEquals(DeskShortcut.SEARCH, deskShortcut(Key.K, 'k'.code, command = true, childFocused = true))
        assertEquals(DeskShortcut.SHORTCUTS, deskShortcut(Key.F1, 0, command = false, childFocused = true))
        // The old precedence bug: Ctrl+/ opened search; only Ctrl+K does now.
        assertNull(deskShortcut(Key.Slash, '/'.code, command = true, childFocused = false))
        assertNull(deskShortcut(Key.A, 'a'.code, command = false, childFocused = false))
    }

    @Test
    fun connectedShowsOnlyAfterTheConnectionWasLost() {
        assertFalse(showsServerNotice(up = true, lastUp = null, lost = false)) // start, sign-in
        assertTrue(showsServerNotice(up = false, lastUp = null, lost = false))
        assertTrue(showsServerNotice(up = true, lastUp = false, lost = true))
        assertFalse(showsServerNotice(up = true, lastUp = true, lost = true))
        assertTrue(showsServerNotice(up = false, lastUp = null, lost = true)) // «Reintentar» still offline
    }

    @Test
    fun aHalfTypedDateIsNotTheStoredOne() {
        val day = LocalDate(1990, 5, 17)
        assertTrue(typedDateValid("17051990", day, required = true))
        assertFalse(typedDateValid("1705", day, required = false)) // optional or not, half typed blocks
        assertFalse(typedDateValid("31022020", null, required = false)) // not a real day: value stays null
        assertFalse(typedDateValid("", day, required = true)) // a required date emptied over the old one
        assertTrue(typedDateValid("", day, required = false)) // an optional one comes back on leaving
        assertTrue(typedDateValid("", null, required = true)) // empty and nothing held: the form's own check says so
    }

    private class MemoryDisk : SyncStorage {
        val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }

    @Test
    fun draftsAreKeptPerKeyAndCleared() {
        val disk = MemoryDisk()
        val a = draftKey("prescription", "ana@x.ec", 1, "0102", consultationId = 7)
        val b = draftKey("prescription", "ana@x.ec", 1, "0102", consultationId = 8)
        assertNotEquals(a, b)
        assertNotEquals(a, draftKey("prescription", "luis@x.ec", 1, "0102", consultationId = 7))
        DraftStore(disk) { 10 }.put(a, "{}", savedAt = 5)
        val reopened = DraftStore(disk) { 10 } // after a restart, from the (encrypted, on desktop) store
        assertEquals(5, reopened[a]?.savedAt)
        assertNull(reopened[b])
        reopened.clear(a)
        assertNull(DraftStore(disk) { 10 }[a])
    }

    @Test
    fun withoutAnEncryptedStoreDraftsStayInMemory() {
        val store = DraftStore(null) { 10 }
        store.put("k", "{}", savedAt = 1)
        assertEquals("{}", store["k"]?.json)
        store.clear("k")
        assertNull(store["k"])
    }
}
