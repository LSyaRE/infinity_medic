package com.luminesway.infinityclinic

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** F1 T8, R-23: a new window only uses a server on its port that proves it is this app's. */
class LocalServerIdentityTest {
    private fun tmp(): File = Files.createTempDirectory("identity").toFile().apply { deleteOnExit() }

    @Test
    fun matchingIdentityIsOurs() {
        val dir = tmp()
        val id = newLocalIdentity()
        saveLocalIdentity(dir, id)
        var asked: String? = null
        assertTrue(isOwnLocalServer(dir, 9090) { asked = it; id })
        assertEquals("http://127.0.0.1:9090$LOCAL_IDENTITY_PATH", asked)
    }

    @Test
    fun foreignServerIsRefused() {
        val dir = tmp()
        saveLocalIdentity(dir, newLocalIdentity())
        assertFalse(isOwnLocalServer(dir, 9090) { "other" })
    }

    @Test
    fun silentPortIsRefused() {
        val dir = tmp()
        saveLocalIdentity(dir, newLocalIdentity())
        assertFalse(isOwnLocalServer(dir, 9090) { null })
    }

    @Test
    fun noIdentityFileIsRefused() = assertFalse(isOwnLocalServer(tmp(), 9090) { "x" })

    @Test
    fun identitiesAreRandom() = assertNotEquals(newLocalIdentity(), newLocalIdentity())
}
