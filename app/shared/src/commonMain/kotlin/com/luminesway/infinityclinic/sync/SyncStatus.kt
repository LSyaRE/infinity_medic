package com.luminesway.infinityclinic.sync

import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.clientOutdated
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.serverUp
import com.luminesway.infinityclinic.ui.WithTooltip
import com.luminesway.infinityclinic.ui.focusRing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** H6: what the header's status pill says, most urgent first ([headerStatus]). */
internal enum class HeaderStatus {
    /** A06: the server refuses this app until it is updated. */
    OUTDATED,
    /** The app's own server doesn't answer (on the desktop, the one inside the app). */
    SERVER_DOWN,
    /** Desktop sync isn't signed in to the central server: after a restart (the session lives in memory) or once it ended. */
    CONNECT,
    SYNCING,
    /** The central server didn't answer the last pass: the app keeps working on this computer (R-26). */
    OFFLINE,
    CONFLICTS,
    /** The last pass failed for another reason (rejected data, a second factor to enable...): Configuración says which. */
    FAILED,
    /** Clinics where the account is a member that can't sync yet ([SyncState.pending]). */
    PENDING,
    SYNCED,
    ;

    /** P11: a state that needs the user; only moving into one of these is announced. */
    val problem: Boolean get() = this in setOf(OUTDATED, SERVER_DOWN, OFFLINE, CONFLICTS, FAILED)
}

/**
 * H6: the one state the header shows. [outdated] and [serverUp] are the app's server ([clientOutdated],
 * [com.luminesway.infinityclinic.serverUp]); without [sync] (every platform but the desktop, or no sync server set)
 * only those count, and a healthy server shows nothing. [connected] false, or a [syncError] of
 * [SyncError.REMOTE_SESSION], asks to connect again.
 */
internal fun headerStatus(
    outdated: Boolean,
    serverUp: Boolean?,
    sync: Boolean,
    connected: Boolean = false,
    running: Boolean = false,
    syncError: SyncError? = null,
    conflicts: Int = 0,
    pending: Int = 0,
): HeaderStatus? = when {
    outdated -> HeaderStatus.OUTDATED
    serverUp == false -> HeaderStatus.SERVER_DOWN
    !sync -> null
    !connected || syncError == SyncError.REMOTE_SESSION -> HeaderStatus.CONNECT
    running -> HeaderStatus.SYNCING
    syncError == SyncError.NETWORK -> HeaderStatus.OFFLINE
    conflicts > 0 -> HeaderStatus.CONFLICTS
    syncError != null -> HeaderStatus.FAILED
    pending > 0 -> HeaderStatus.PENDING
    else -> HeaderStatus.SYNCED
}

/**
 * H6: the header's one connection and sync control, left of the avatar: an icon and a word (icon only when not
 * [wide], the word then in its tooltip and for screen readers), never color alone. Screen readers hear the word and
 * its explanation (the tooltip's text), and are told politely only when it moves into a problem state (offline,
 * conflicts, failed, outdated, server down), not on every «Sincronizando»/«Sincronizado» or each retry while offline.
 * Pending clinics are only counted here, in words and tooltip; which ones is in Configuración › Servidor.
 *
 * «Conectar sincronización» asks for the sync password right there, «N conflictos» opens the conflicts, everything
 * else [onOpenServerSettings] (Configuración › Servidor, where sync lives). Draws nothing while all is well on a
 * platform without sync.
 */
@Composable
internal fun SyncStatusPill(wide: Boolean, onOpenServerSettings: () -> Unit, modifier: Modifier = Modifier) {
    val sync = LocalSync.current
    val openConflicts = LocalOpenConflicts.current
    val status = headerStatus(
        clientOutdated, serverUp, sync != null, sync?.remoteToken != null, sync?.running == true, sync?.error,
        sync?.state?.conflicts?.size ?: 0, sync?.state?.pending?.size ?: 0,
    ) ?: return
    var askPassword by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val conflicts = sync?.state?.conflicts?.size ?: 0
    val pending = sync?.state?.pending?.size ?: 0
    val label = when (status) {
        HeaderStatus.OUTDATED -> stringResource(Res.string.client_outdated_badge)
        HeaderStatus.SERVER_DOWN -> stringResource(if (getPlatform().hasLocalServer) Res.string.server_local_down_badge else Res.string.server_offline_badge)
        HeaderStatus.CONNECT -> stringResource(Res.string.sync_status_connect)
        HeaderStatus.SYNCING -> stringResource(Res.string.sync_status_running)
        HeaderStatus.OFFLINE -> stringResource(Res.string.server_offline_badge)
        HeaderStatus.CONFLICTS -> pluralStringResource(Res.plurals.sync_status_conflicts, conflicts, conflicts)
        HeaderStatus.FAILED -> stringResource(Res.string.sync_status_failed)
        HeaderStatus.PENDING -> pluralStringResource(Res.plurals.sync_status_pending, pending, pending)
        HeaderStatus.SYNCED -> stringResource(Res.string.sync_status_synced)
    }
    val tooltip = when (status) {
        HeaderStatus.OUTDATED -> stringResource(Res.string.client_outdated)
        HeaderStatus.SERVER_DOWN -> stringResource(Res.string.server_disconnected)
        HeaderStatus.CONNECT -> stringResource(Res.string.sync_status_connect_hint)
        HeaderStatus.SYNCING -> label
        HeaderStatus.OFFLINE -> stringResource(Res.string.sync_offline_hint)
        HeaderStatus.CONFLICTS -> stringResource(Res.string.sync_status_conflicts_hint)
        HeaderStatus.FAILED -> sync?.error?.let { stringResource(it.message) } ?: label
        // Count only: the clinic names stay in Configuración › Servidor, not in a header anyone nearby can read.
        HeaderStatus.PENDING -> pluralStringResource(Res.plurals.sync_status_pending_hint, pending, pending)
        HeaderStatus.SYNCED -> sync?.state?.lastSync?.let { stringResource(Res.string.sync_status_last, displayTime(it).takeLast(5)) }
            ?: stringResource(Res.string.sync_never)
    }
    // P11: announce a problem once; back to SYNCED/PENDING/CONNECT re-arms it. The 2s keep the live region set long
    // enough for the platform to pick the change up. ponytail: a fixed delay, an explicit announce API if one lands.
    var announced by remember { mutableStateOf<HeaderStatus?>(null) }
    LaunchedEffect(status) {
        if (status.problem) { delay(2000); announced = status } else if (status != HeaderStatus.SYNCING) announced = null
    }
    val live = status.problem && status != announced
    val spoken = if (tooltip != label) "$label. $tooltip" else label
    // Blocking states sit on errorContainer; «Conectar» is the one to act on, in primary; the rest stay quiet.
    val (background, content) = when (status) {
        HeaderStatus.OUTDATED, HeaderStatus.SERVER_DOWN -> colors.errorContainer to colors.onErrorContainer
        HeaderStatus.CONNECT -> Color.Transparent to colors.primary
        HeaderStatus.CONFLICTS, HeaderStatus.FAILED -> Color.Transparent to colors.error
        else -> Color.Transparent to colors.onSurfaceVariant
    }
    val icon: DrawableResource? = when (status) {
        HeaderStatus.OUTDATED -> Res.drawable.ic_system_update
        HeaderStatus.SERVER_DOWN -> if (getPlatform().hasLocalServer) Res.drawable.ic_warning else Res.drawable.ic_cloud_off
        HeaderStatus.CONNECT -> Res.drawable.ic_key
        HeaderStatus.SYNCING -> null // a spinner
        HeaderStatus.OFFLINE -> Res.drawable.ic_cloud_off
        HeaderStatus.CONFLICTS, HeaderStatus.FAILED -> Res.drawable.ic_warning
        HeaderStatus.PENDING -> Res.drawable.ic_schedule
        HeaderStatus.SYNCED -> Res.drawable.ic_cloud_done
    }
    WithTooltip(if (wide) tooltip else "$label · $tooltip".takeIf { tooltip != label } ?: label) {
        Surface(
            onClick = {
                when (status) {
                    HeaderStatus.CONNECT -> askPassword = true
                    HeaderStatus.CONFLICTS -> openConflicts()
                    else -> onOpenServerSettings()
                }
            },
            shape = CircleShape,
            color = background,
            contentColor = content,
            modifier = modifier.focusRing(CircleShape),
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {
                        contentDescription = spoken
                        if (live) liveRegion = LiveRegionMode.Polite
                    }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = if (wide) 12.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp))
                else CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = content)
                if (wide) {
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
    if (askPassword && sync != null) SyncPasswordDialog(sync, onDismiss = { askPassword = false })
}
