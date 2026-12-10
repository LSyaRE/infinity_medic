package com.luminesway.infinityclinic

import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.Destination.*
import com.luminesway.infinityclinic.ui.WindowSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The pure decisions behind adapt batch 1: window classes (A2) and what system back closes (A4). */
class AdaptLogicTest {
    @Test
    fun windowClassesFollowMaterialBreakpoints() {
        assertEquals(WindowSize.COMPACT, WindowSize.of(599.dp))
        assertEquals(WindowSize.MEDIUM, WindowSize.of(600.dp))
        assertEquals(WindowSize.MEDIUM, WindowSize.of(839.dp))
        assertEquals(WindowSize.EXPANDED, WindowSize.of(840.dp))
        assertEquals(WindowSize.LARGE, WindowSize.of(1200.dp))
    }

    @Test
    fun backClosesTheInnermostThingFirst() {
        assertEquals(ShellBack.CLOSE_SEARCH, shellBack(searchOpen = true, patientOpen = true, sectionOpen = true, editingClinic = false, destination = PATIENTS))
        assertEquals(ShellBack.CLOSE_SECTION, shellBack(false, patientOpen = true, sectionOpen = true, editingClinic = false, destination = PATIENTS))
        assertEquals(ShellBack.CLOSE_PATIENT, shellBack(false, patientOpen = true, sectionOpen = false, editingClinic = false, destination = DASHBOARD))
        assertEquals(ShellBack.CLOSE_CLINIC_EDITOR, shellBack(false, false, false, editingClinic = true, destination = CLINICS))
        assertEquals(ShellBack.PREVIOUS_DESTINATION, shellBack(false, false, false, false, SETTINGS))
        assertEquals(ShellBack.CLOSE_SCHEDULE, shellBack(false, false, false, false, AGENDA, scheduleTab = true))
        // Inicio with nothing open: the system takes back and the app leaves.
        assertNull(shellBack(false, false, false, false, DASHBOARD))
    }

    @Test
    fun historyKeepsEachDestinationOnceAndEndsAtInicio() {
        var history = emptyList<Destination>()
        history = history.visiting(DASHBOARD, PATIENTS)
        history = history.visiting(PATIENTS, AGENDA)
        history = history.visiting(AGENDA, PATIENTS)
        history = history.visiting(PATIENTS, AGENDA)
        assertEquals(listOf(DASHBOARD, PATIENTS), history) // back and forth doesn't pile up
        assertEquals(history, history.visiting(AGENDA, AGENDA))
        assertEquals(emptyList(), history.visiting(AGENDA, DASHBOARD))
    }
}
