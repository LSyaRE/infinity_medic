package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.ProfileError
import com.luminesway.infinityclinic.auth.cleaned
import com.luminesway.infinityclinic.auth.validate
import kotlin.test.Test
import kotlin.test.assertEquals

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
        assertEquals(setOf(ProfileError.FIELD_TOO_LONG), empty.copy(license = "1".repeat(81)).validate())
        assertEquals(setOf(ProfileError.PHOTO_NOT_IMAGE), empty.copy(photo = "bm8=").validate())
    }
}
