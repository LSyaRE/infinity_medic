package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.ui.focusRing
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Top-level destinations reachable from the navigation bar or rail. */
enum class Destination(val label: StringResource, val icon: DrawableResource) {
    DASHBOARD(Res.string.nav_dashboard, Res.drawable.ic_dashboard),
    PATIENTS(Res.string.nav_patients, Res.drawable.ic_person),
    AGENDA(Res.string.nav_agenda, Res.drawable.ic_event), // F8: everyone; what each one sees is the server's (R-21)
    TEAM(Res.string.nav_team, Res.drawable.ic_group), // only for who manages a team: see destinationsFor
    MEDICATIONS(Res.string.nav_medications, Res.drawable.ic_pharmacy), // everyone reads the catalog; prescribers and the administrator edit it
    CLINICS(Res.string.nav_clinics, Res.drawable.ic_hospital),
    SETTINGS(Res.string.nav_settings, Res.drawable.ic_settings),
    PROFILE(Res.string.profile_title, Res.drawable.ic_person), // from the account menu, not the navigation
}

/** What the account sees in [clinic]: "Equipo" only for its administrator and branch heads. */
fun destinationsFor(clinic: Clinic): List<Destination> =
    Destination.entries.filter { it != Destination.PROFILE && (it != Destination.TEAM || clinic.managesTeam) }

/** What the system back does in the shell (A4), most specific first: [shellBack]. */
internal enum class ShellBack { CLOSE_SEARCH, CLOSE_SECTION, CLOSE_PATIENT, CLOSE_CLINIC_EDITOR, CLOSE_SCHEDULE, PREVIOUS_DESTINATION }

/**
 * A4: what back closes, or null to let the system have it (the app goes to the background). Dialogs and sheets
 * aren't here: they close on back themselves, through the same path as Esc (and its discard guard). Agenda's
 * «Horario» tab ([scheduleTab]) goes back to «Citas» first. Inicio is the last stop: back there leaves the app.
 */
internal fun shellBack(
    searchOpen: Boolean,
    patientOpen: Boolean,
    sectionOpen: Boolean,
    editingClinic: Boolean,
    destination: Destination,
    scheduleTab: Boolean = false,
): ShellBack? = when {
    searchOpen -> ShellBack.CLOSE_SEARCH
    patientOpen && sectionOpen -> ShellBack.CLOSE_SECTION
    patientOpen -> ShellBack.CLOSE_PATIENT
    editingClinic -> ShellBack.CLOSE_CLINIC_EDITOR
    scheduleTab -> ShellBack.CLOSE_SCHEDULE
    destination != Destination.DASHBOARD -> ShellBack.PREVIOUS_DESTINATION
    else -> null
}

/**
 * The destinations back walks through after going [from] → [to]: each one once, the most recent last, so going back
 * and forth between two pages doesn't pile up. Reaching Inicio clears it, since back from there leaves the app.
 */
internal fun List<Destination>.visiting(from: Destination, to: Destination): List<Destination> = when (to) {
    from -> this
    Destination.DASHBOARD -> emptyList()
    else -> filter { it != from && it != to } + from
}

/** The destinations the phone's bottom bar shows itself; the rest sit behind «Más». */
internal val BarDestinations = listOf(Destination.DASHBOARD, Destination.PATIENTS, Destination.AGENDA)

/**
 * The bottom navigation bar of compact windows (A1): Inicio, Pacientes, Agenda and «Más».
 *
 * Use it below 600dp; wider windows use [AppNavigationRail], which lists every destination. Labels are always shown,
 * so icons carry no description. «Más» opens a bottom sheet with the rest of [destinations] (Equipo when the account
 * sees it, Clínicas, Configuración) and is the highlighted item while one of them, or Mi perfil, is open.
 *
 * @param destinations what the account may open ([destinationsFor]); the bar's own three are always there.
 * @param onDestinationClick called with the picked destination, also from the sheet (which then closes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigationBar(
    current: Destination,
    destinations: List<Destination>,
    onDestinationClick: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    var moreOpen by remember { mutableStateOf(false) }
    NavigationBar(modifier, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        BarDestinations.forEach { destination ->
            NavigationBarItem(
                selected = destination == current,
                onClick = { onDestinationClick(destination) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                label = { NavLabel(stringResource(destination.label)) },
                modifier = Modifier.focusRing(MaterialTheme.shapes.large),
            )
        }
        NavigationBarItem(
            selected = current !in BarDestinations,
            onClick = { moreOpen = true },
            icon = { Icon(painterResource(Res.drawable.ic_menu), contentDescription = null) },
            label = { NavLabel(stringResource(Res.string.nav_more)) },
            modifier = Modifier.focusRing(MaterialTheme.shapes.large),
        )
    }
    if (moreOpen) {
        val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        val scope = rememberCoroutineScope()
        ModalBottomSheet(
            onDismissRequest = { moreOpen = false },
            sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            (destinations - BarDestinations.toSet()).forEach { destination ->
                // Settings sits apart from the work areas, as on the rail.
                if (destination == Destination.SETTINGS) HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp))
                NavigationDrawerItem(
                    label = { Text(stringResource(destination.label)) },
                    icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                    selected = destination == current,
                    onClick = {
                        onDestinationClick(destination)
                        scope.launch { sheet.hide() }.invokeOnCompletion { moreOpen = false }
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).focusRing(MaterialTheme.shapes.large),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * The navigation rail of windows 600dp and wider (A1): every destination the account sees, Configuración at the
 * bottom, apart from the work areas. Labels are always shown; the current destination is highlighted.
 */
@Composable
fun AppNavigationRail(current: Destination, destinations: List<Destination>, onDestinationClick: (Destination) -> Unit) {
    // 96dp so "Configuración" fits on one line.
    NavigationRail(Modifier.width(RailWidth), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Spacer(Modifier.height(12.dp))
        destinations.forEach { destination ->
            if (destination == Destination.SETTINGS) Spacer(Modifier.weight(1f))
            NavigationRailItem(
                selected = destination == current,
                onClick = { onDestinationClick(destination) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                label = { NavLabel(stringResource(destination.label)) },
                modifier = Modifier.padding(vertical = 4.dp).focusRing(MaterialTheme.shapes.large),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Width of [AppNavigationRail]; the page beside it lays out by what is left. */
internal val RailWidth = 96.dp

@Preview
@Composable
private fun AppNavigationBarPreview() {
    MaterialTheme {
        AppNavigationBar(Destination.AGENDA, Destination.entries - Destination.PROFILE, {})
    }
}

/** P6: a bar or rail label on one line, ellipsized under large text rather than broken mid-word; read whole aloud. */
@Composable
private fun NavLabel(text: String) = Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
