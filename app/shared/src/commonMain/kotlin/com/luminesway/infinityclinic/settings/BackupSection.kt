package com.luminesway.infinityclinic.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.backup.BackupStatus
import com.luminesway.infinityclinic.backup.Backups
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * R-23: makes the day's backup when the app opens, and tells through [snackbar] if it failed. Nothing where there is
 * no local database ([com.luminesway.infinityclinic.Platform.backups] is null). One per app.
 */
@Composable
fun BackupWatcher(snackbar: SnackbarHostState) {
    val backups = remember { getPlatform().backups } ?: return
    LaunchedEffect(backups) {
        val status = withContext(Dispatchers.Default) { backups.backUpIfDue() }
        if (status?.ok == false) snackbar.showSnackbar(getString(Res.string.backup_failed_notice), withDismissAction = true)
    }
}

/**
 * R-23: Settings › Server › Backups on desktop: the last backup and its check, «Back up now» and «Restore».
 * A restore is confirmed in a dialog and applies on the next start ([Backups.restoreOnNextStart]); the access log
 * names [email] as who asked for it (R-22).
 */
@Composable
internal fun BackupSection(backups: Backups, email: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var last by remember { mutableStateOf<BackupStatus?>(null) }
    var names by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(true) }
    var restoring by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    suspend fun reload() = withContext(Dispatchers.Default) { backups.last() to backups.names() }.let { (l, n) ->
        last = l; names = n; busy = false
    }
    LaunchedEffect(backups) { reload() }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.backup_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Res.string.backup_body),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val status = last
        when {
            status == null -> Text(stringResource(Res.string.backup_never), style = MaterialTheme.typography.bodySmall)
            status.ok -> Text(stringResource(Res.string.backup_last_ok, displayTime(status.at)), style = MaterialTheme.typography.bodySmall)
            else -> Text(
                stringResource(Res.string.backup_last_failed, displayTime(status.at), status.error.orEmpty()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        if (pending) Text(stringResource(Res.string.backup_restore_pending), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { busy = true; scope.launch { withContext(Dispatchers.Default) { backups.backUp() }; reload() } },
                enabled = !busy,
            ) { Text(stringResource(Res.string.backup_now)) }
            OutlinedButton(onClick = { restoring = true }, enabled = !busy && names.isNotEmpty()) {
                Text(stringResource(Res.string.backup_restore))
            }
        }
    }
    if (restoring) {
        RestoreDialog(
            names,
            onConfirm = { name ->
                restoring = false
                scope.launch { withContext(Dispatchers.Default) { backups.restoreOnNextStart(name, email) }; pending = true }
            },
            onDismiss = { restoring = false },
        )
    }
}

/** Picks the backup to restore (newest preselected) and confirms, saying the current data is kept first. */
@Composable
private fun RestoreDialog(names: List<String>, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(names.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.backup_restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.backup_restore_body))
                for (name in names) {
                    Row(
                        Modifier.fillMaxWidth().selectable(name == selected, onClick = { selected = name }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(name == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(name.removeSuffix(".db.enc"), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onConfirm(selected) }) { Text(stringResource(Res.string.backup_restore_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.sync_cancel)) } },
    )
}
