package com.luminesway.infinityclinic.patients

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.AppDrawerSheet
import com.luminesway.infinityclinic.Destination
import com.luminesway.infinityclinic.auth.AuthResponse
import demo1.app.shared.generated.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ContentMaxWidth = 960.dp
private val WideLayout = 600.dp

/** App shell: header, search and side menu shared by every destination; only the body changes. UI only for now. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainScreen(
    snackbar: SnackbarHostState,
    session: AuthResponse?,
    onLoginClick: () -> Unit,
    onLogout: () -> Unit,
    // ponytail: fictitious data until the patient backend exists.
    patients: List<PatientSummary> = SamplePatients,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var destination by remember { mutableStateOf(Destination.DASHBOARD) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var selectedPatient by remember { mutableStateOf<PatientSummary?>(null) }
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val createPatient: (String?) -> Unit = { name ->
        searchOpen = false
        scope.launch {
            val message = if (name.isNullOrBlank()) getString(Res.string.patients_create_soon)
            else getString(Res.string.patients_create_soon_named, name)
            // Replace whatever is showing (e.g. the persistent "disconnected" notice) so this answer is seen now.
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message, withDismissAction = true)
        }
    }

    // Desk shortcuts: "/" or Ctrl/⌘+K open search, Ctrl/⌘+N new patient. The palette handles its own keys.
    LaunchedEffect(searchOpen) { if (!searchOpen) rootFocus.requestFocus() }
    val shortcuts = Modifier.focusRequester(rootFocus).focusable().onPreviewKeyEvent { event ->
        if (searchOpen || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val command = event.isCtrlPressed || event.isMetaPressed
        when {
            drawer.isOpen && event.key == Key.Escape -> { scope.launch { drawer.close() }; true }
            command && event.key == Key.K || event.key == Key.Slash -> { searchOpen = true; true }
            command && event.key == Key.N -> { createPatient(null); true }
            else -> false
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            AppDrawerSheet(current = destination) { picked ->
                scope.launch {
                    drawer.close()
                    when (picked) {
                        Destination.DASHBOARD, Destination.PATIENTS -> { destination = picked; selectedPatient = null }
                        else -> {
                            snackbar.currentSnackbarData?.dismiss()
                            snackbar.showSnackbar(
                                getString(Res.string.option_soon, getString(picked.label)),
                                withDismissAction = true,
                            )
                        }
                    }
                }
            }
        },
        modifier = shortcuts,
    ) {
    SharedTransitionLayout(Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WideLayout
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                ClinicTopBar(
                    wide, searchOpen, session,
                    onMenuClick = { scope.launch { drawer.open() } },
                    onSearchClick = { searchOpen = true },
                    onLoginClick, onLogout,
                )
            },
            // Narrow screens: thumb-reachable FAB. Wide screens: the action sits next to the page title.
            floatingActionButton = {
                if (!wide) {
                    ExtendedFloatingActionButton(
                        onClick = { createPatient(null) },
                        icon = { Icon(painterResource(Res.drawable.ic_add), contentDescription = null) },
                        text = { Text(stringResource(Res.string.patients_create)) },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            ContentColumn(Modifier.padding(padding)) {
                Spacer(Modifier.height(if (wide) 40.dp else 24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(destination.label),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (wide) {
                        Button(onClick = { createPatient(null) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(Res.string.patients_create))
                        }
                    }
                }
                val patient = selectedPatient
                if (patient == null && destination == Destination.PATIENTS) {
                    PatientsTable(patients, onPatientClick = { selectedPatient = it })
                } else if (patient == null) {
                    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.Center) {
                        EmptyPatients()
                    }
                } else {
                    PatientOverview(
                        patient,
                        onSectionClick = { section ->
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                snackbar.showSnackbar(
                                    getString(Res.string.option_soon, getString(section.title)),
                                    withDismissAction = true,
                                )
                            }
                        },
                        onClose = { selectedPatient = null },
                    )
                }
            }
        }
        // Drawn over the whole window, header included, so the backdrop dims everything.
        SearchPalette(
            visible = searchOpen,
            patients = patients,
            onDismiss = { searchOpen = false },
            onPatientSelected = { selectedPatient = it; searchOpen = false },
            onAddPatient = { createPatient(it) },
        )
    }
    }
    }
}

/** Centered column shared by the top bar and the content, so both sit on one axis. */
@Composable
private fun ContentColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().padding(horizontal = 24.dp), content = content)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.ClinicTopBar(
    wide: Boolean,
    searchOpen: Boolean,
    session: AuthResponse?,
    onMenuClick: () -> Unit,
    onSearchClick: () -> Unit,
    onLoginClick: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        ContentColumn {
            Row(Modifier.height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                // Pulled into the gutter so the brand text stays on the content axis.
                IconButton(onClick = onMenuClick, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(painterResource(Res.drawable.ic_menu), stringResource(Res.string.nav_open_menu))
                }
                Text(
                    stringResource(Res.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.offset(x = (-8).dp),
                )
                if (wide) {
                    Spacer(Modifier.width(32.dp))
                    Box(Modifier.weight(1f)) {
                        SearchTrigger(searchOpen, onSearchClick, Modifier.widthIn(max = 420.dp).fillMaxWidth())
                    }
                    Spacer(Modifier.width(16.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                    SearchIconTrigger(searchOpen, onSearchClick)
                }
                AccountAction(session, onLoginClick, onLogout)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun AccountAction(session: AuthResponse?, onLoginClick: () -> Unit, onLogout: () -> Unit) {
    if (session == null) {
        TextButton(onClick = onLoginClick) {
            Text(stringResource(Res.string.account_login))
        }
        return
    }
    var menuOpen by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.account_menu)
    Box {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Box(
                Modifier.size(32.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    session.email.first().uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            Text(
                session.email,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.auth_logout)) },
                onClick = { menuOpen = false; onLogout() },
            )
        }
    }
}
