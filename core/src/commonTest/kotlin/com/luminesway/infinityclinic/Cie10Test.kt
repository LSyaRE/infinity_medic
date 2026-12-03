package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.cie10.Cie10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Cie10Test {

    @Test
    fun searchesByCodePrefix() {
        assertEquals(listOf("J06.9"), Cie10.search("J06").map { it.code })
        assertEquals(listOf("J06.9"), Cie10.search("j06.9").map { it.code })
        assertEquals(listOf("J00", "J02.9", "J03.9", "J06.9"), Cie10.search("J0").map { it.code })
    }

    @Test
    fun searchesByWordsWithOrWithoutAccents() {
        assertEquals(listOf("J06.9"), Cie10.search("infeccion respiratoria").map { it.code })
        assertEquals(listOf("J06.9"), Cie10.search("Infección  RESPIRATORIA").map { it.code })
        assertEquals(listOf("G43.9"), Cie10.search("migrana").map { it.code })
        assertTrue(Cie10.search("respiratoria infeccion urinaria").isEmpty())
        assertTrue(Cie10.search("   ").isEmpty())
    }

    @Test
    fun respectsTheLimit() {
        assertTrue(Cie10.search("J").size > 3)
        assertEquals(listOf("J00", "J02.9", "J03.9"), Cie10.search("J", limit = 3).map { it.code })
        assertTrue(Cie10.search("J", limit = 0).isEmpty())
    }

    @Test
    fun findsExactCodesOnly() {
        assertEquals("Cefalea", Cie10.find("r51")?.title)
        assertEquals("J06.9", Cie10.find("J069")?.code)
        assertNull(Cie10.find("J06"))
        assertEquals("2018", Cie10.VERSION)
    }
}
