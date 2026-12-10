package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.consultations.ExamOrder
import com.luminesway.infinityclinic.consultations.ExamOrderError
import com.luminesway.infinityclinic.consultations.ExamOrderStatus
import com.luminesway.infinityclinic.consultations.cleaned
import com.luminesway.infinityclinic.consultations.examResultErrors
import com.luminesway.infinityclinic.consultations.mayBeAnnulledBy
import com.luminesway.infinityclinic.consultations.ordersExams
import com.luminesway.infinityclinic.consultations.validate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExamOrderTest {
    private val ok = ExamOrder(consultationId = 1, items = listOf("Biometría hemática"), indication = "Control anual")

    @Test fun validOrderHasNoErrors() = assertEquals(emptySet(), ok.validate())

    @Test fun blankItemsAndIndicationAreRefused() {
        assertEquals(
            setOf(ExamOrderError.NO_ITEMS, ExamOrderError.INDICATION_REQUIRED),
            ok.copy(items = listOf(" "), indication = "").cleaned().validate(),
        )
    }

    @Test fun limitsAreEnforced() {
        assertTrue(ExamOrderError.TOO_MANY_ITEMS in ok.copy(items = List(31) { "x" }).validate())
        assertTrue(ExamOrderError.ITEM_TOO_LONG in ok.copy(items = listOf("x".repeat(121))).validate())
    }

    @Test fun annulmentOnlyNeedsTheOriginal() {
        assertEquals(setOf(ExamOrderError.ORIGINAL_REQUIRED), ExamOrder(1, status = ExamOrderStatus.ANULADA).validate())
        assertEquals(emptySet(), ExamOrder(1, status = ExamOrderStatus.ANULADA, replacesId = 4).validate())
        assertTrue(ExamOrderError.ORIGINAL_REQUIRED in ok.copy(replacesId = 4).validate()) // an order never replaces another
    }

    @Test fun resultMustBeImageOrPdfUpTo5Mb() {
        assertEquals(setOf(ExamOrderError.RESULT_INVALID), examResultErrors("hola".encodeToByteArray()))
        assertEquals(setOf(ExamOrderError.RESULT_TOO_BIG), examResultErrors("%PDF-".encodeToByteArray() + ByteArray(5_000_000)))
        assertEquals(emptySet(), examResultErrors("%PDF-1.7".encodeToByteArray()))
    }

    @Test fun onlyPrescribingProfessionsOrderExams() {
        assertTrue(StaffType.MEDICINA.ordersExams)
        assertFalse(StaffType.ENFERMERIA.ordersExams)
    }

    @Test fun authorOrAdminAnnuls() {
        val mine = ok.copy(authorEmail = "a@x.ec")
        assertTrue(mine.mayBeAnnulledBy("A@x.ec", false))
        assertFalse(mine.mayBeAnnulledBy("b@x.ec", false))
        assertTrue(mine.mayBeAnnulledBy("b@x.ec", true))
    }
}
