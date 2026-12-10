package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.isRecoveryShape
import com.luminesway.infinityclinic.auth.isTotpShape
import com.luminesway.infinityclinic.auth.normalizeMfaCode
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.requiresMfa
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MfaTest {
    @Test fun codesAreNormalizedBeforeTheirShapeIsChecked() {
        assertEquals("123456", normalizeMfaCode(" 123 456 "))
        assertTrue(isTotpShape(normalizeMfaCode("123 456")))
        assertTrue(isRecoveryShape(normalizeMfaCode("ABCDE-FGHIJ")))
        assertFalse(isTotpShape("12345"))
        assertFalse(isRecoveryShape("abcde-fghi1")) // '1' is not Base32
    }

    @Test fun healthChainAndAdminsRequireMfa() {
        val base = Clinic(name = "Norte")
        assertTrue(base.copy(role = Role.ADMIN, myStaffType = StaffType.RECEPCION).requiresMfa)
        assertTrue(base.copy(role = Role.WORKER, myStaffType = StaffType.ENFERMERIA).requiresMfa)
        assertFalse(base.copy(role = Role.WORKER, myStaffType = StaffType.RECEPCION).requiresMfa)
    }
}
