package com.luminesway.infinityclinic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import demo1.app.shared.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Top-level destinations reachable from the side menu. */
enum class Destination(val label: StringResource, val icon: DrawableResource) {
    DASHBOARD(Res.string.nav_dashboard, Res.drawable.ic_dashboard),
    PATIENTS(Res.string.nav_patients, Res.drawable.ic_person),
    CLINICS(Res.string.nav_clinics, Res.drawable.ic_hospital),
    SETTINGS(Res.string.nav_settings, Res.drawable.ic_settings),
}

/** Side menu content. [current] is highlighted so the user always knows where they are. */
@Composable
fun AppDrawerSheet(current: Destination, onDestinationClick: (Destination) -> Unit) {
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
            stringResource(Res.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 16.dp),
        )
        Destination.entries.forEach { destination ->
            if (destination == Destination.SETTINGS) {
                // Settings sits apart from the work areas.
                HorizontalDivider(Modifier.padding(horizontal = 28.dp, vertical = 8.dp))
            }
            NavigationDrawerItem(
                label = { Text(stringResource(destination.label)) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                selected = destination == current,
                onClick = { onDestinationClick(destination) },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
            )
        }
    }
}
