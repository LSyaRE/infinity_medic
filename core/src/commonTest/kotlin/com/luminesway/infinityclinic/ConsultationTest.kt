package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.ConsultationError
import com.luminesway.infinityclinic.consultations.Diagnosis
import com.luminesway.infinityclinic.consultations.DiagnosisKind
import com.luminesway.infinityclinic.consultations.Vitals
import com.luminesway.infinityclinic.consultations.validate
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsultationTest {
    private val now = 1_800_000_000_000L

    @Test
    fun acceptsACatalogDiagnosisAndNormalizesItsCode() {
        val c = Consultation(reason = " Tos ", diagnoses = listOf(Diagnosis("j069", "", DiagnosisKind.PRESUNTIVO))).cleaned()
        assertEquals(emptySet(), c.validate(now))
        assertEquals("J06.9", c.diagnoses.single().code)
        assertEquals("Tos", c.reason)
        assertEquals(true, c.diagnoses.single().description.isNotEmpty()) // the catalog title fills a blank one
    }

    @Test
    fun rejectsUnknownCodesOtherSystemsBlankReasonFutureDatesAndImpossibleVitals() {
        val bad = Consultation(
            reason = " ",
            diagnoses = listOf(Diagnosis("Z99.99", "inventado", DiagnosisKind.DEFINITIVO)),
            attendedAt = now + 3_600_000,
            vitals = Vitals(oxygenSaturation = 150),
        )
        assertEquals(ConsultationError.entries.toSet() - ConsultationError.ATTENDED_TIME_INVALID, bad.validate(now)) // that one is the app's (C26)
        val cie11 = Consultation(reason = "Tos", diagnoses = listOf(Diagnosis("J06.9", "x", DiagnosisKind.DEFINITIVO, system = "CIE-11")))
        assertEquals(setOf(ConsultationError.DIAGNOSIS_UNKNOWN), cie11.validate(now))
        assertEquals(emptySet(), Consultation(reason = "Tos", attendedAt = now + 60_000).validate(now)) // clock skew
    }
}
