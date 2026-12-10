package com.luminesway.infinityclinic

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** F1 T7 (R-23): the desktop's sync state (it holds patient data) is encrypted on disk. */
class EncryptedSyncStorageTest {
    private val key = "ab".repeat(32)
    private val dir = createTempDirectory().toFile()

    @Test
    fun roundTrip() {
        EncryptedSyncStorage(dir, key).write("sync-1.json", """{"a":1}""")
        assertEquals("""{"a":1}""", EncryptedSyncStorage(dir, key).read("sync-1.json"))
    }

    @Test
    fun fileOnDiskIsNotPlain() {
        EncryptedSyncStorage(dir, key).write("s.json", "Torres")
        val raw = File(dir, "s.json").readText()
        assertTrue(raw.startsWith("ICSYNC1:"))
        assertFalse("Torres" in raw)
    }

    @Test
    fun plainLegacyFileIsReadThenRewrittenEncrypted() {
        File(dir, "s.json").writeText("""{"base":{}}""")
        assertEquals("""{"base":{}}""", EncryptedSyncStorage(dir, key).read("s.json"))
        assertTrue(File(dir, "s.json").readText().startsWith("ICSYNC1:"))
        assertEquals("""{"base":{}}""", EncryptedSyncStorage(dir, key).read("s.json"))
    }

    @Test
    fun wrongKeyFailsLoudly() {
        EncryptedSyncStorage(dir, key).write("s.json", "x")
        assertFailsWith<IllegalStateException> { EncryptedSyncStorage(dir, "cd".repeat(32)).read("s.json") }
    }

    @Test
    fun missingFileIsNull() = assertNull(EncryptedSyncStorage(dir, key).read("nope.json"))
}
