package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.canSubmitMfaCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MfaLoginStepTest {
    @Test fun submitOnlyWithACompleteCode() {
        assertFalse(canSubmitMfaCode("12345"))
        assertTrue(canSubmitMfaCode("123 456"))
        assertTrue(canSubmitMfaCode("abcde-fghij"))
    }
}
