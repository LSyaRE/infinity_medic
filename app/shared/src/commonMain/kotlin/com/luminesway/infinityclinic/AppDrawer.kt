package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.ui.focusRing
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicLogo
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Top-level destinations reachable from the side menu. */
enum class Destination(val label: StringResource, val icon: DrawableResource) {
    DASHBOARD(Res.string.nav_dashboard, Res.drawable.ic_dashboard),
    PATIENTS(Res.string.nav_patients, Res.drawable.ic_person),
    AGENDA(Res.string.nav_agenda, Res.drawable.ic_event), // F8: everyone; what each one sees is the server's (R-21)
    TEAM(Res.string.nav_team, Res.drawable.ic_group), // only for who manages a team: see destinationsFor
    CLINICS(Res.string.nav_clinics, Res.drawable.ic_hospital),
    SETTINGS(Res.string.nav_settings, Res.drawable.ic_settings),
    PROFILE(Res.string.profile_title, Res.drawable.ic_person), // from the account menu, not the side menu
}

/** What the account sees in [clinic]: "Equipo" only for its administrator and branch heads. */
fun destinationsFor(clinic: Clinic): List<Destination> =
    Destination.entries.filter { it != Destination.PROFILE && (it != Destination.TEAM || clinic.managesTeam) }

/** Side menu content. [current] is highlighted so the user always knows where they are. */
@Composable
fun AppDrawerSheet(current: Destination, clinic: Clinic, onDestinationClick: (Destination) -> Unit) {
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Same identity as the header: the clinic's logo, then its full name.
        Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 16.dp)) {
            ClinicLogo(clinic, 40.dp, maxWidth = 160.dp)
            Spacer(Modifier.height(12.dp))
            Text(clinic.name, style = MaterialTheme.typography.titleLarge)
        }
        destinationsFor(clinic).forEach { destination ->
            if (destination == Destination.SETTINGS) {
                // Settings sits apart from the work areas.
                HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp))
            }
            NavigationDrawerItem(
                label = { Text(stringResource(destination.label)) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                selected = destination == current,
                onClick = { onDestinationClick(destination) },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).focusRing(),
            )
        }
    }
}

/** Wide screens: the destinations stay visible at the side instead of behind the menu button. */
@Composable
fun AppNavigationRail(current: Destination, destinations: List<Destination>, onDestinationClick: (Destination) -> Unit) {
    // 96dp so "Configuración" fits on one line.
    NavigationRail(Modifier.width(96.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Spacer(Modifier.height(12.dp))
        destinations.forEach { destination ->
            if (destination == Destination.SETTINGS) Spacer(Modifier.weight(1f))
            NavigationRailItem(
                selected = destination == current,
                onClick = { onDestinationClick(destination) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                label = { Text(stringResource(destination.label)) },
                modifier = Modifier.padding(vertical = 4.dp).focusRing(MaterialTheme.shapes.large),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}
