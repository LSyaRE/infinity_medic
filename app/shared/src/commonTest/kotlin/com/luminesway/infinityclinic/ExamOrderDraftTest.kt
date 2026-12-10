package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.consultations.ExamOrderDraft
import com.luminesway.infinityclinic.consultations.ExamOrderError
import com.luminesway.infinityclinic.consultations.errors
import com.luminesway.infinityclinic.consultations.toOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class ExamOrderDraftTest {
    @Test fun draftSplitsOneExamPerLine() {
        val d = ExamOrderDraft(consultationId = 7, itemsText = "Glucosa\n\n Urea ", indication = "Control")
        assertEquals(listOf("Glucosa", "Urea"), d.toOrder().items)
        assertEquals(emptySet(), d.errors())
    }

    @Test fun emptyDraftAsksForExamsAndIndication() {
        assertEquals(setOf(ExamOrderError.NO_ITEMS, ExamOrderError.INDICATION_REQUIRED), ExamOrderDraft(consultationId = 7, itemsText = "\n ").errors())
    }
}
