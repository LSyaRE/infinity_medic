package com.luminesway.infinityclinic.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Material 3 window width classes the shell lays out by (A2): navigation, header and page action.
 *
 * Derive it from the width the shell gets ([of] with a `BoxWithConstraints` `maxWidth`), never from the device:
 * a phone in landscape or a tablet in split screen is whatever width it has. Components that measure their own
 * container (two-column forms, [AppointmentRow], the step dialog's buttons) keep their own thresholds.
 */
enum class WindowSize {
    /** Below 600dp: phones in portrait. Bottom navigation bar, FAB, icon-only search. */
    COMPACT,

    /** 600–839dp: small tablets, phones in landscape. Navigation rail. */
    MEDIUM,

    /** 840–1199dp: tablets, narrow desktop windows. */
    EXPANDED,

    /** 1200dp and wider: desktop windows. */
    LARGE;

    companion object {
        /** The class of a window (or pane) [width] wide. */
        fun of(width: Dp): WindowSize = when {
            width < 600.dp -> COMPACT
            width < 840.dp -> MEDIUM
            width < 1200.dp -> EXPANDED
            else -> LARGE
        }
    }
}
