package com.luminesway.infinityclinic

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.AuthScreen
import com.luminesway.infinityclinic.patients.MainScreen
import com.luminesway.infinityclinic.theme.ClinicTheme

@Composable
@Preview
fun App() {
    ClinicTheme {
        val snackbar = remember { SnackbarHostState() }
        ServerStatusWatcher(snackbar)
        // ponytail: session lives in memory, so it ends when the app closes. Persist the token when needed.
        var session by remember { mutableStateOf<AuthResponse?>(null) }
        var showAuth by remember { mutableStateOf(false) }

        if (showAuth) {
            AuthScreen(
                snackbar,
                onAuthenticated = { session = it; showAuth = false },
                onBack = { showAuth = false },
            )
        } else {
            MainScreen(
                snackbar,
                session,
                onLoginClick = { showAuth = true },
                onLogout = { session = null },
            )
        }
    }
}
