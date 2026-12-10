package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.SyncHost
import com.luminesway.infinityclinic.settings.rememberSettingsStore
import com.luminesway.infinityclinic.settings.ProvideAppSettings
import com.luminesway.infinityclinic.settings.AppSettings
import com.luminesway.infinityclinic.settings.BackupWatcher
import com.luminesway.infinityclinic.ui.trackInputMode
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.AuthScreen
import com.luminesway.infinityclinic.clinics.SignedInApp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.session_expired
import com.luminesway.infinityclinic.resources.account_deleted
import com.luminesway.infinityclinic.resources.account_restored
import com.luminesway.infinityclinic.auth.ACCOUNT_RETENTION_DAYS
import com.luminesway.infinityclinic.patients.display
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import com.luminesway.infinityclinic.theme.ClinicTheme

@Composable
@Preview
fun App(onTitleChange: (String) -> Unit = {}) {
    val store = rememberSettingsStore()
    val settings = remember(store) { AppSettings(store) }
    ProvideAppSettings(settings) {
    ClinicTheme(settings.style, settings.customColor, settings.customDark) {
        val snackbar = remember { SnackbarHostState() }
        ServerStatusWatcher(snackbar)
        BackupWatcher(snackbar)
        // ponytail: session lives in memory, so it ends when the app closes. Persist the token when needed.
        var session by remember { mutableStateOf<AuthResponse?>(null) }
        // App-level scope: the screen that noticed the expiry leaves composition, which would cancel its own notice.
        val scope = rememberCoroutineScope()
        val sessionExpired = {
            session = null
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(getString(Res.string.session_expired), withDismissAction = true)
            }
            Unit
        }

        // Health data app: nothing is shown before signing in, so the login is the first screen.
        Box(Modifier.fillMaxSize().trackInputMode()) {
        when (val current = session) {
            null -> {
                LaunchedEffect(Unit) { onTitleChange(APP_TITLE) }
                AuthScreen(snackbar, onAuthenticated = {
                    session = it
                    if (it.restored) scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(getString(Res.string.account_restored), withDismissAction = true)
                    }
                })
            }
            else -> SyncHost(current, snackbar) {
                SignedInApp(
                    snackbar, current, onLogout = { session = null }, onSessionExpired = sessionExpired, onTitleChange,
                    onAccountClosed = {
                        session = null
                        // Told here: the signed-in screens are gone. The date is when the server erases the data.
                        val erasedOn = Clock.System.todayIn(TimeZone.currentSystemDefault())
                            .plus(ACCOUNT_RETENTION_DAYS, DateTimeUnit.DAY).display()
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            snackbar.showSnackbar(getString(Res.string.account_deleted, erasedOn), withDismissAction = true)
                        }
                    },
                )
            }
        }
        }
    }
}
}

/** Window/tab title outside a clinic; inside one it reads "<Clínica> — Infinity Clinic". */
const val APP_TITLE = "Infinity Clinic"
