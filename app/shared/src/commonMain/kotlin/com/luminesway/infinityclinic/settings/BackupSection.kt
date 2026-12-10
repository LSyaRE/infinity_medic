package com.luminesway.infinityclinic.settings

import androidx.compose.foundation.selection.selectableGroup
import com.luminesway.infinityclinic.ui.DialogTitle
import com.luminesway.infinityclinic.ui.focusRing
import com.luminesway.infinityclinic.ui.clickableRow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.backup.BackupStatus
import com.luminesway.infinityclinic.backup.Backups
import com.luminesway.infinityclinic.backup.WrongRecoveryPhrase
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PasswordField
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.path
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
 *
 * A14: also the recovery phrase (made here, shown once) and «Restore from another computer», which picks a backup
 * with its `clinic.recovery` beside it and asks for the phrase ([Backups.importForeign]); both fold behind one row (D3).
 */
@Composable
internal fun BackupSection(backups: Backups, email: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var last by remember { mutableStateOf<BackupStatus?>(null) }
    var names by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(true) }
    var restoring by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var hasRecovery by remember { mutableStateOf(true) }
    var phrase by remember { mutableStateOf<String?>(null) }
    var changingPhrase by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<PlatformFile?>(null) }
    suspend fun reload() = withContext(Dispatchers.Default) { Triple(backups.last(), backups.names(), backups.hasRecovery()) }.let { (l, n, r) ->
        last = l; names = n; hasRecovery = r; busy = false
    }
    val picker = rememberFilePickerLauncher(type = FileKitType.File(extensions = listOf("enc"))) { file -> importing = file }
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
            OutlinedButton(
                onClick = { busy = true; scope.launch { withContext(Dispatchers.Default) { backups.backUp() }; reload() } },
                enabled = !busy,
            ) { Text(stringResource(Res.string.backup_now)) }
            OutlinedButton(onClick = { restoring = true }, enabled = !busy && names.isNotEmpty()) {
                Text(stringResource(Res.string.backup_restore))
            }
        }
        // D3: the recovery phrase and restoring another computer's backup are rare: folded behind one row whose
        // hint keeps a missing phrase in sight (in the error color), like the clinic form's «Datos regulatorios».
        var open by rememberSaveable { mutableStateOf(false) }
        val foldState = stringResource(if (open) Res.string.state_expanded else Res.string.state_collapsed)
        Row(
            Modifier.fillMaxWidth().clickableRow({ open = !open }, shape = MaterialTheme.shapes.small)
                .semantics {
                    stateDescription = foldState
                    if (open) collapse { open = false; true } else expand { open = true; true }
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(if (open) Res.drawable.ic_expand_more else Res.drawable.ic_chevron_right), contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.backup_recovery_title), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(if (hasRecovery) Res.string.backup_recovery_ready else Res.string.backup_recovery_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasRecovery) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        }
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 28.dp)) {
                OutlinedButton(
                    onClick = {
                        busy = true
                        changingPhrase = hasRecovery
                        scope.launch { phrase = withContext(Dispatchers.Default) { backups.setUpRecovery() }; reload() }
                    },
                    enabled = !busy,
                ) { Text(stringResource(if (hasRecovery) Res.string.backup_recovery_change else Res.string.backup_recovery_create)) }
                OutlinedButton(onClick = { picker.launch() }, enabled = !busy) { Text(stringResource(Res.string.backup_import)) }
            }
        }
    }
    phrase?.let { shown ->
        RecoveryPhraseDialog(shown, changingPhrase, onConfirmed = { phrase = null })
    }
    importing?.let { file ->
        ForeignRestoreDialog(
            file.name,
            onImport = { typed ->
                // Throws back to the dialog, which shows why; the phrase is only held in its field.
                withContext(Dispatchers.Default) { backups.importForeign(file.path, typed, email) }
                importing = null
                pending = true
                reload()
            },
            onDismiss = { importing = null },
        )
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
        title = { DialogTitle(stringResource(Res.string.backup_restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.backup_restore_body))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (name in names) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
                            .selectable(name == selected, onClick = { selected = name }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(name == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(name.removeSuffix(".db.enc"), style = MaterialTheme.typography.bodyMedium)
                    }
                } }
            }
        },
        confirmButton = { Button(onClick = { onConfirm(selected) }) { Text(stringResource(Res.string.backup_restore_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/**
 * A14, R-23: shows the new recovery [phrase] once and closes only when two of its groups, picked at random, are typed
 * back, so it was really written down. [changing]: says that earlier copies of the block open with the old phrase.
 * The phrase is already in force when this opens, so there is no way out but «Ya la guardé»: no Cancelar, and neither
 * Esc nor a click outside closes it (H5), since a phrase closed unseen is a lost key.
 */
@Composable
private fun RecoveryPhraseDialog(phrase: String, changing: Boolean, onConfirmed: () -> Unit) {
    val groups = remember(phrase) { phrase.split('-') }
    val asked = remember(phrase) { groups.indices.shuffled().take(2).sorted() }
    val typed = remember(phrase) { mutableStateListOf("", "") }
    val matches = asked.indices.all { normalizedGroup(typed[it]) == groups[asked[it]] }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { DialogTitle(stringResource(Res.string.backup_recovery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(phrase, style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace))
                Text(stringResource(Res.string.backup_recovery_body))
                if (changing) Text(stringResource(Res.string.backup_recovery_change_note), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(Res.string.backup_recovery_check, asked[0] + 1, asked[1] + 1))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in asked.indices) {
                        OutlinedTextField(
                            typed[i], { typed[i] = it }, Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(Res.string.backup_recovery_group, asked[i] + 1)) },
                        )
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onConfirmed, enabled = matches) { Text(stringResource(Res.string.backup_recovery_done)) } },
    )
}

/** A typed group without case, spaces or dashes, as the phrase itself is read when it is unwrapped. */
private fun normalizedGroup(text: String) = text.uppercase().filter { it in 'A'..'Z' || it in '2'..'7' }

/**
 * A14: asks for the recovery phrase of the picked backup [fileName] and runs [onImport] with it, which throws if it
 * can't: a wrong phrase or a missing `clinic.recovery` are said here and the dialog stays open.
 */
@Composable
private fun ForeignRestoreDialog(fileName: String, onImport: suspend (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { DialogTitle(stringResource(Res.string.backup_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.backup_import_body, fileName))
                PasswordField(
                    typed, { typed = it; error = null }, stringResource(Res.string.backup_import_phrase),
                    supportingText = error ?: "", isError = error != null,
                )
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            LoadingButton(
                stringResource(Res.string.backup_restore_confirm),
                onClick = {
                    working = true
                    scope.launch {
                        error = try {
                            onImport(typed)
                            null
                        } catch (e: WrongRecoveryPhrase) {
                            getString(Res.string.local_key_recover_wrong)
                        } catch (e: IllegalArgumentException) {
                            getString(Res.string.backup_import_no_block)
                        } catch (e: Exception) {
                            getString(Res.string.backup_import_failed, e.message.orEmpty())
                        }
                        working = false
                    }
                },
                loading = working,
                enabled = typed.isNotBlank(),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
