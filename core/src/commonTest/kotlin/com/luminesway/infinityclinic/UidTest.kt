package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Clinic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UidTest {
    @Test
    fun newUidsAreValidAndDistinct() {
        val a = newUid()
        val b = newUid()
        assertTrue(isValidUid(a))
        assertNotEquals(a, b)
        assertEquals(UID_LENGTH, a.length)
    }

    @Test
    fun garbageIsNotAUid() {
        assertFalse(isValidUid(""))
        assertFalse(isValidUid("x".repeat(36)))
        assertFalse(isValidUid("1700000001"))
        assertFalse(isValidUid(newUid().uppercase())) // another spelling of a valid one
    }

    @Test
    fun payloadsWithoutUidStillDecode() {
        val c = WireJson.decodeFromString<Clinic>("""{"name":"Norte","branches":[{"name":"Matriz"}]}""")
        assertNull(c.uid)
        assertNull(c.branches.single().uid)
    }
}
