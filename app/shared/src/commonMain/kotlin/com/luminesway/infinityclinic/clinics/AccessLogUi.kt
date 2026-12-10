package com.luminesway.infinityclinic.clinics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.audit.MemberChange
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val AccessAction.label: StringResource
    get() = when (this) {
        AccessAction.READ -> Res.string.access_action_read
        AccessAction.CREATE -> Res.string.access_action_create
        AccessAction.UPDATE -> Res.string.access_action_update
        AccessAction.DELETE -> Res.string.access_action_delete
        AccessAction.RESTORE -> Res.string.access_action_restore
        AccessAction.EXPORT -> Res.string.access_action_export
        AccessAction.PRINT -> Res.string.access_action_print
        AccessAction.REVEAL_NAME -> Res.string.access_action_reveal_name
        AccessAction.ERASE_CONTACT -> Res.string.access_action_erase_contact
        AccessAction.MEMBER_ADD -> Res.string.access_action_member_add
        AccessAction.MEMBER_UPDATE -> Res.string.access_action_member_update
        AccessAction.MEMBER_REMOVE -> Res.string.access_action_member_remove
        AccessAction.LOG_BROKEN -> Res.string.access_action_log_broken
        AccessAction.SYNC_PULL -> Res.string.access_action_sync_pull
        AccessAction.LIST -> Res.string.access_action_list
        AccessAction.DOCUMENT_CHANGED -> Res.string.access_action_document_changed
    }

/** R-21: what a team change gave the member, e.g. "Rol: Trabajador → Jefe de sucursal · Tipo de personal: Enfermería". */
@Composable
private fun MemberChange.describe(): String = listOfNotNull(
    role?.let { stringResource(Res.string.team_role) + ": " + listOfNotNull(oldRole, it).map { r -> stringResource(r.label) }.joinToString(" → ") },
    branch?.let { stringResource(Res.string.team_branch) + ": " + listOfNotNull(oldBranch, it).joinToString(" → ") },
    staffType?.let {
        stringResource(Res.string.team_staff_type) + ": " + listOfNotNull(oldStaffType, it).map { t -> stringResource(t.label) }.joinToString(" → ")
    },
).joinToString(" · ")

/** How many lines are drawn. ponytail: the newest ones only; add paging if admins need to scroll further back. */
private const val SHOWN_ENTRIES = 200

/**
 * The clinic's access log (R-22) for its administrator, at the end of "Equipo": who opened or changed which
 * patient or team member, and when. Loaded only when asked for, and warns when the server found the log altered.
 */
@Composable
internal fun AccessLogSection(session: AuthResponse, clinic: Clinic, onSessionExpired: () -> Unit) {
    val api = remember { ClinicApi() }
    var open by remember(clinic.id) { mutableStateOf(false) }
    var log by remember(clinic.id) { mutableStateOf<AccessLog?>(null) }
    var failed by remember(clinic.id) { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(clinic.id, open, reload) {
        if (!open) return@LaunchedEffect
        failed = false
        when (val result = api.accessLog(session.token, clinic.id)) {
            is ApiResult.Ok -> log = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    val colors = MaterialTheme.colorScheme
    Column {
        Text(stringResource(Res.string.access_log_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(Res.string.access_log_intro), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        val current = log
        when {
            !open -> OutlinedButton(onClick = { open = true }) { Text(stringResource(Res.string.access_log_show)) }
            failed -> Column {
                Text(stringResource(Res.string.access_log_failed), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
            }
            current == null -> CircularProgressIndicator()
            else -> Column {
                if (!current.intact) {
                    Text(stringResource(Res.string.access_log_altered), style = MaterialTheme.typography.bodyMedium, color = colors.error)
                    Spacer(Modifier.height(8.dp))
                }
                if (current.entries.isEmpty()) {
                    Text(stringResource(Res.string.access_log_empty), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                } else {
                    Surface(shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant), color = colors.surface) {
                        Column {
                            current.entries.take(SHOWN_ENTRIES).forEachIndexed { i, entry ->
                                if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(
                                        "${stringResource(entry.action.label)} · ${entry.member ?: entry.document}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    entry.change?.let { change ->
                                        Text(change.describe(), style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Text(
                                        "${displayTime(entry.at)} · ${entry.email}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
