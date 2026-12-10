package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.ui.StepFlow
import com.luminesway.infinityclinic.ui.parseTypedDate
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StepFlowTest {
    private val steps = listOf("a", "b", "c", "review")

    @Test
    fun nextStaysOnAnInvalidStepAndShowsItsErrors() {
        val flow = StepFlow("a")
        assertFalse(flow.showsErrors("a"))
        flow.next(steps, invalid = setOf("a"))
        assertEquals("a", flow.step)
        assertTrue(flow.showsErrors("a"))
        flow.next(steps, invalid = emptySet())
        assertEquals("b", flow.step)
    }

    @Test
    fun theStepListReachesUpToTheFirstInvalidStep() {
        val flow = StepFlow("a")
        assertEquals(0, flow.reachable(steps, setOf("a")))
        assertEquals(2, flow.reachable(steps, setOf("c")))
        assertEquals(3, flow.reachable(steps, emptySet())) // a correction: anywhere, the review included
        flow.jump("c")
        assertEquals(2, flow.reachable(steps, setOf("a"))) // already past it: back is always open
        assertTrue(flow.showsErrors("a")) // leaving a step shows its errors
    }

    @Test
    fun finishSavesOnlyWhenAllIsValidElseOpensTheFirstInvalidStep() {
        val flow = StepFlow("review")
        assertFalse(flow.finish(steps, setOf("c", "b")))
        assertEquals("b", flow.step)
        assertTrue(flow.showsErrors("b"))
        assertTrue(flow.finish(steps, emptySet()))
    }

    @Test
    fun typedDatesAreRealDaysOnly() {
        assertEquals(LocalDate(1990, 5, 17), parseTypedDate("17051990"))
        assertNull(parseTypedDate("3102202"))
        assertNull(parseTypedDate("31022024"))
        assertEquals(LocalDate(2024, 2, 29), parseTypedDate("29022024"))
    }
}
