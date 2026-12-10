package com.luminesway.infinityclinic.clinics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.SectionHeader
import com.luminesway.infinityclinic.ui.SettingRow
import kotlinx.coroutines.launch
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
        AccessAction.NODE_LOG_BROKEN -> Res.string.access_action_node_log_broken
        AccessAction.SCHEDULE -> Res.string.access_action_schedule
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

/**
 * The clinic's access log (R-22) for its administrator, a page of "Equipo" ([AccessLogEntry] opens it): who opened or
 * changed which patient or team member, and when. Loaded when the page opens, and warns when the server found the
 * log altered.
 * F6: the server sends it in pages; "Load more" at the end adds the next, older one while there is one. The warning
 * comes from the first page, which the server verifies for the whole clinic.
 */
@Composable
internal fun AccessLogPage(session: AuthResponse, clinic: Clinic, onBack: () -> Unit, onSessionExpired: () -> Unit) {
    val api = remember { ClinicApi() }
    val scope = rememberCoroutineScope()
    var log by remember(clinic.id) { mutableStateOf<AccessLog?>(null) }
    var failed by remember(clinic.id) { mutableStateOf(false) }
    var loadingMore by remember(clinic.id) { mutableStateOf(false) }
    var moreFailed by remember(clinic.id) { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    fun loadMore(from: AccessLog, before: Long) = scope.launch {
        loadingMore = true
        moreFailed = false
        when (val result = api.accessLog(session.token, clinic.id, before)) {
            is ApiResult.Ok -> log = from.copy(entries = from.entries + result.value.entries, nextBefore = result.value.nextBefore)
            ApiResult.SessionExpired -> onSessionExpired()
            else -> moreFailed = true
        }
        loadingMore = false
    }
    LaunchedEffect(clinic.id, reload) {
        failed = false
        when (val result = api.accessLog(session.token, clinic.id)) {
            is ApiResult.Ok -> log = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(Res.string.access_log_title), onBack, Modifier.offset(x = (-12).dp))
        Text(stringResource(Res.string.access_log_intro), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        val current = log
        when {
            failed -> Column {
                Text(stringResource(Res.string.access_log_failed), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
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
                            current.entries.forEachIndexed { i, entry ->
                                if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(
                                        "${stringResource(entry.action.label)} · ${entry.member
                                            ?: entry.currentDocument?.let { stringResource(Res.string.access_log_document_was, it, entry.document) }
                                            ?: entry.document}",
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
                    current.nextBefore?.let { before ->
                        Spacer(Modifier.height(12.dp))
                        if (moreFailed) {
                            Text(stringResource(Res.string.access_log_failed), style = MaterialTheme.typography.bodyMedium, color = colors.error)
                            Spacer(Modifier.height(8.dp))
                        }
                        LoadingButton(stringResource(Res.string.access_log_more), loadingMore, onClick = { loadMore(current, before) })
                    }
                }
            }
        }
    }
}

/**
 * R-22: the line in "Equipo" that opens the access log ([AccessLogPage]), for the clinic's administrator only.
 */
@Composable
internal fun AccessLogEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    SettingRow(Res.string.access_log_title, Res.string.access_log_intro, modifier) {
        OutlinedButton(onClick = onOpen) { Text(stringResource(Res.string.access_log_show)) }
    }
}
