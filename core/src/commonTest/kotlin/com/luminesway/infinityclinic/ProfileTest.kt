package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.ProfileError
import com.luminesway.infinityclinic.auth.cleaned
import com.luminesway.infinityclinic.auth.validate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfileTest {

    @Test
    fun profileFallsBackToEmailCleansAndValidates() {
        val empty = Profile(email = "ana@clinica.com")
        assertEquals("A", empty.initials)
        assertEquals("ana@clinica.com", empty.displayName)
        assertEquals(emptySet(), empty.validate())

        val typed = Profile(email = "ana@clinica.com", name = "  Ana   María  Torres ", phone = " ", title = " Odontóloga ")
        val cleaned = typed.cleaned()
        assertEquals("Ana María Torres", cleaned.name)
        assertEquals("AM", cleaned.initials)
        assertEquals(null, cleaned.phone)
        assertEquals("Odontóloga", cleaned.title)

        assertEquals(setOf(ProfileError.NAME_TOO_LONG), empty.copy(name = "a".repeat(81)).validate())
        assertEquals(setOf(ProfileError.FIELD_TOO_LONG), empty.copy(acessRegistration = "1".repeat(81)).validate())
        assertEquals(setOf(ProfileError.PHOTO_NOT_IMAGE), empty.copy(photo = "bm8=").validate())
    }

    // R-42
    @Test
    fun cedulaIsCheckedWithModulo10() {
        assertTrue(isValidCedula("1710034065"))
        assertTrue(isValidCedula("0926687856"))
        assertTrue(isValidCedula("3050000003")) // province 30: Ecuadorians abroad
        assertFalse(isValidCedula("1710034066")) // wrong check digit
        assertFalse(isValidCedula("2510034060")) // province 25 doesn't exist
        assertFalse(isValidCedula("1770034065")) // third digit 7: not a natural person
        assertFalse(isValidCedula("171003406")) // 9 digits
        assertFalse(isValidCedula("17100340a5"))

        val empty = Profile(email = "ana@clinica.com")
        assertEquals(setOf(ProfileError.CEDULA_INVALID), empty.copy(cedula = "1710034066").validate())
        assertEquals(emptySet(), empty.copy(cedula = " 1710034065 ").validate())
        assertEquals(emptySet(), empty.copy(cedula = " ").validate())
    }
}
