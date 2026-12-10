package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.consultations.Issuer
import com.luminesway.infinityclinic.consultations.IssuerGap
import com.luminesway.infinityclinic.consultations.gaps
import com.luminesway.infinityclinic.consultations.issuerGaps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** R-42 (F3): only a complete professional profile issues prescriptions and certificates. */
class IssuerTest {
    @Test
    fun gapsListWhatIsMissing() {
        assertEquals(setOf(IssuerGap.CEDULA, IssuerGap.ACESS_REGISTRATION), Issuer("Ana", "MEDICINE", null, null, " ", null).gaps())
        assertEquals(setOf(IssuerGap.CEDULA), Issuer("Ana", "MEDICINE", null, "0102030401", "1005-2019-1", null).gaps()) // bad check digit
        assertTrue(Issuer("Ana", "MEDICINE", null, "0102030400", "1005-2019-1", null).gaps().isEmpty())
        assertEquals(IssuerGap.entries.toSet(), Issuer(null, null, null, null, null, null).gaps())
    }

    @Test
    fun profileGapsMatchTheIssuers() {
        assertEquals(setOf(IssuerGap.NAME, IssuerGap.PROFESSION), Profile(cedula = "0102030400", acessRegistration = "1005-2019-1").issuerGaps())
        assertTrue(Profile(name = "Ana", cedula = "0102030400", acessRegistration = "1005-2019-1", profession = Profession.MEDICINE).issuerGaps().isEmpty())
    }
}
