package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionStatus
import com.luminesway.infinityclinic.consultations.prescriptionTimeline
import kotlin.test.Test
import kotlin.test.assertEquals

class PrescriptionTimelineTest {
    @Test fun timelineIsNewestFirstWithReplacement() {
        val a = Prescription(consultationId = 1, id = 1, issuedAt = 10, replacedById = 3)
        val b = Prescription(consultationId = 2, id = 2, issuedAt = 20)
        val void = Prescription(consultationId = 1, id = 3, issuedAt = 30, status = PrescriptionStatus.ANULADA, replacesId = 1)
        assertEquals(listOf(b to null, a to void), prescriptionTimeline(listOf(a, b, void)))
    }
}
