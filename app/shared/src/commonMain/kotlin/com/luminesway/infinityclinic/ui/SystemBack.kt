package com.luminesway.infinityclinic.ui

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.luminesway.infinityclinic.getPlatform

/**
 * Answers the system back (Android's button and predictive gesture, iOS's edge swipe) with [onBack] while [enabled].
 *
 * Use it for a page that replaces another inside the shell (a sub-page, an open patient); dialogs and sheets already
 * close on back through their `onDismissRequest`. The most recently composed enabled handler wins, so a sub-page's
 * handler runs before the shell's. With none enabled, back leaves the app. Does nothing on desktop and web
 * ([com.luminesway.infinityclinic.Platform.hasSystemBack]): there Esc keeps its own paths.
 *
 * @param onBack called once the back gesture completes; a cancelled predictive gesture doesn't call it.
 */
@Composable
fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit) {
    if (!hasSystemBack) return
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = onBack)
}

private val hasSystemBack by lazy { getPlatform().hasSystemBack }
