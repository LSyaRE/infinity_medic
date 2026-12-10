package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.groupedSecret
import kotlin.test.Test
import kotlin.test.assertEquals

class MfaSetupTest {
    @Test fun secretIsGroupedForTyping() {
        assertEquals("GEZD GNBV GY3T QOJQ", groupedSecret("GEZDGNBVGY3TQOJQ"))
    }
}
