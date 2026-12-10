package com.luminesway.infinityclinic

import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class EpochTest {
    /** A09 (R-12): the epoch outlives reopening the file; [renewEpoch] replaces it. */
    @Test
    fun aDatabaseKeepsItsEpochAndANewOneReplacesIt() {
        val path = File.createTempFile("epoch", ".db").apply { deleteOnExit() }.path
        val first = databaseEpoch(connectDatabase(path))
        UUID.fromString(first) // a valid uid
        assertEquals(first, databaseEpoch(connectDatabase(path)))
        renewEpoch(connectDatabase(path))
        assertNotEquals(first, databaseEpoch(connectDatabase(path)))
    }
}
