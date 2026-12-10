package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A modal form split in short steps: title, progress bar, «Paso n de m · …» with a one-line hint, the step's fields,
 * then Cancelar on the left and Volver / Siguiente on the right.
 *
 * Use it for long forms (new patient, consultation) so they never show a wall of fields; a short form is a plain
 * dialog. The caller owns the current step and its validation: this only draws the frame and reports the buttons.
 * Volver is hidden on the first step; on the last one Siguiente becomes a [LoadingButton] with [saveLabel].
 * A click outside doesn't close it, so typed data isn't lost by accident; Esc and Cancelar call [onCancel].
 *
 * @param step the current step, 0-based, below [stepCount].
 * @param stepTitle the current step's name, shown after «Paso n de m».
 * @param stepHint one line on what the step asks for.
 * @param saveLabel the last step's button ("Guardar paciente").
 * @param saving true while the save runs: the last button shows a spinner and is disabled.
 * @param onCancel runs on Cancelar, Esc or Back. Ask before discarding typed data here.
 * @param onBack runs on Volver; the caller moves to the previous step.
 * @param onNext runs on Siguiente and on the last step's save; the caller validates and moves on or saves.
 * @param header what must stay in sight on every step, above the fields and outside their scroll (the consultation
 *   form's allergies); empty by default.
 * @param content the current step's fields, stacked in a scrolling column.
 */
@Composable
fun StepDialog(
    title: String,
    step: Int,
    stepCount: Int,
    stepTitle: String,
    stepHint: String,
    saveLabel: String,
    saving: Boolean,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth(),
        ) {
            // Only the fields scroll: the title, the step, [header] and the buttons stay in sight.
            Column(Modifier.padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { (step + 1f) / stepCount }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text(stringResource(Res.string.wizard_step, step + 1, stepCount, stepTitle), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(stepHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                header()
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 8.dp)) { content() }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text(stringResource(Res.string.action_cancel)) }
                    Spacer(Modifier.weight(1f))
                    if (step > 0) {
                        OutlinedButton(onClick = onBack) { Text(stringResource(Res.string.action_back)) }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (step == stepCount - 1) LoadingButton(saveLabel, loading = saving, onClick = onNext)
                    else Button(onClick = onNext) { Text(stringResource(Res.string.action_next)) }
                }
            }
        }
    }
}

@Preview
@Composable
private fun StepDialogPreview() {
    MaterialTheme {
        StepDialog(
            title = stringResource(Res.string.patients_create), step = 1, stepCount = 4,
            stepTitle = stringResource(Res.string.new_patient_step_contact),
            stepHint = stringResource(Res.string.new_patient_step_contact_hint),
            saveLabel = stringResource(Res.string.new_patient_save), saving = false,
            onCancel = {}, onBack = {}, onNext = {},
        ) {
            OutlinedTextField("", {}, label = { Text(stringResource(Res.string.new_patient_phone)) }, modifier = Modifier.fillMaxWidth())
        }
    }
}
