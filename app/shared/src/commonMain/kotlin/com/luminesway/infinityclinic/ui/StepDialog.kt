package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** One step of a [StepDialog]: its name in the step list and the one-line hint under it. */
interface DialogStep {
    val title: StringResource
    val hint: StringResource
    /** Shown as «Opcional · hint»: the form can be saved without it (the new patient's contact and health steps). */
    val optional: Boolean get() = false
}

/**
 * Where a [StepDialog] is ([step]) and which steps already showed their errors ([showsErrors]).
 *
 * A step's errors appear once the user tries to leave it, then update live. Moving forward needs every step before
 * the target valid; moving back never does. The caller says which steps are invalid on each call, since the steps
 * themselves (and their checks) are the caller's.
 */
@Stable
class StepFlow<S>(first: S) {
    var step by mutableStateOf(first)
    private var attempted by mutableStateOf(emptySet<S>())

    /** Whether [s]'s errors are to be shown: the user tried to leave it, or to save. */
    fun showsErrors(s: S) = s in attempted

    /** Siguiente: shows this step's errors and moves on only without them. */
    fun next(steps: List<S>, invalid: Set<S>) {
        attempted = attempted + step
        if (step !in invalid) steps.getOrNull(steps.indexOf(step) + 1)?.let { step = it }
    }

    fun back(steps: List<S>) { steps.getOrNull(steps.indexOf(step) - 1)?.let { step = it } }

    /** A click on the step list; [StepDialog] only offers steps up to [reachable]. */
    fun jump(target: S) {
        attempted = attempted + step
        step = target
    }

    /** The last step reachable from the list: every step before it is valid, or the user is already past it. */
    fun reachable(steps: List<S>, invalid: Set<S>): Int =
        maxOf(steps.indexOf(step), steps.indexOfFirst { it in invalid }.takeIf { it >= 0 } ?: steps.lastIndex)

    /** Saving: true when nothing is [invalid]; otherwise it opens the first invalid step with its errors shown. */
    fun finish(steps: List<S>, invalid: Set<S>): Boolean {
        attempted = attempted + step
        val first = steps.firstOrNull { it in invalid } ?: return true
        attempted = attempted + first
        step = first
        return false
    }
}

/**
 * A modal form split in short steps: title, the list of steps as chips, «Paso n de m · …» with a one-line hint, the
 * step's fields, then Cancelar on the left and Volver / Siguiente on the right.
 *
 * Use it for long forms (new patient, consultation, prescription, consent) so they never show a wall of fields; a
 * short form is a plain dialog. [flow] holds the current step; [invalid] says which steps have errors right now.
 *
 * The dialog keeps one height on every step (the window's, up to 720dp), so the buttons never jump: only the fields
 * scroll, and the buttons stay at the bottom, in two rows on narrow windows. The chips jump to any step before the
 * first invalid one (a correction, valid from the start, can go anywhere). Volver is hidden on the first step; on the
 * last one Siguiente becomes a [LoadingButton] with [saveLabel], which saves only when every step is valid and
 * otherwise opens the first one with errors. With [review] the last step is a [ReviewStep] and the button before it
 * reads «Revisar». A click outside doesn't close it, so typed data isn't lost; Esc and Cancelar call [onCancel].
 *
 * @param steps the steps in order; may change while open (the new patient's representative step).
 * @param saveLabel the save button, naming the consequence ("Guardar consulta", "Emitir receta").
 * @param saving true while the save runs: the save button shows a spinner and is disabled.
 * @param onCancel runs on Cancelar, Esc or Back. Ask before discarding typed data here.
 * @param onSave runs when the save button is pressed and no step is [invalid].
 * @param saveFromFirstStep the save button shows on every step, enabled once the first step is valid; the other
 *   steps are optional (new patient).
 * @param header what must stay in sight on every step, above the fields and outside their scroll (the patient's
 *   allergies); empty by default.
 * @param content the current step's fields, stacked in a scrolling column.
 */
@Composable
fun <S : DialogStep> StepDialog(
    title: String,
    flow: StepFlow<S>,
    steps: List<S>,
    invalid: Set<S>,
    saveLabel: String,
    saving: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    review: Boolean = false,
    saveFromFirstStep: Boolean = false,
    header: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val step = flow.step
    val index = steps.indexOf(step)
    val isLast = index == steps.lastIndex
    val reachable = flow.reachable(steps, invalid)
    val save = { if (flow.finish(steps, invalid)) onSave() }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = modifier.padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 720.dp).fillMaxHeight(),
        ) {
            // Only the fields scroll: the title, the steps, [header] and the buttons stay in sight.
            Column(Modifier.padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                StepChips(steps, index, reachable, flow, invalid)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(Res.string.wizard_step, index + 1, steps.size, stringResource(step.title)), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(step.hint).let { if (step.optional) stringResource(Res.string.step_optional, it) else it },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                header()
                val scroll = remember(step) { ScrollState(0) }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(top = 8.dp)) { content() }
                Spacer(Modifier.height(16.dp))
                StepButtons(
                    showBack = index > 0,
                    showNext = !isLast,
                    nextLabel = stringResource(if (review && index == steps.lastIndex - 1) Res.string.review_action else Res.string.action_next),
                    showSave = isLast || saveFromFirstStep,
                    saveEnabled = isLast || steps.first() !in invalid,
                    saveLabel = saveLabel,
                    saving = saving,
                    onCancel = onCancel,
                    onBack = { flow.back(steps) },
                    onNext = { flow.next(steps, invalid) },
                    onSave = save,
                )
            }
        }
    }
}

/** The step list: one chip per step, the current one selected; a ✓ on left valid steps, ⚠ on ones with errors shown. */
@Composable
private fun <S : DialogStep> StepChips(steps: List<S>, index: Int, reachable: Int, flow: StepFlow<S>, invalid: Set<S>) {
    val list = rememberLazyListState()
    LaunchedEffect(index) { if (index >= 0) list.animateScrollToItem(index) }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(steps) { i, s ->
            val icon = when {
                i == index || !flow.showsErrors(s) -> null
                s in invalid -> Res.drawable.ic_warning
                else -> Res.drawable.ic_check
            }
            FilterChip(
                selected = i == index,
                onClick = { if (i != index) flow.jump(s) },
                enabled = i <= reachable,
                label = { Text("${i + 1}. ${stringResource(s.title)}") },
                leadingIcon = icon?.let { { Icon(painterResource(it), null, Modifier.size(FilterChipDefaults.IconSize)) } },
            )
        }
    }
}

/** Cancelar left; Volver, Siguiente and the save button right. Below 480dp, Cancelar and Volver go on a row above. */
@Composable
private fun StepButtons(
    showBack: Boolean,
    showNext: Boolean,
    nextLabel: String,
    showSave: Boolean,
    saveEnabled: Boolean,
    saveLabel: String,
    saving: Boolean,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSave: () -> Unit,
) {
    val cancel = @Composable { TextButton(onClick = onCancel) { Text(stringResource(Res.string.action_cancel)) } }
    val back = @Composable { if (showBack) OutlinedButton(onClick = onBack) { Text(stringResource(Res.string.action_back)) } }
    // One filled button: Siguiente is outlined when the save button sits beside it.
    val main = @Composable {
        if (showNext) {
            if (showSave) OutlinedButton(onClick = onNext) { Text(nextLabel) } else Button(onClick = onNext) { Text(nextLabel) }
        }
        if (showSave) LoadingButton(saveLabel, loading = saving, onClick = onSave, enabled = saveEnabled)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                cancel()
                Spacer(Modifier.weight(1f))
                back()
                main()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    cancel()
                    Spacer(Modifier.weight(1f))
                    back()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { main() }
            }
        }
    }
}

private enum class PreviewStep(override val title: StringResource, override val hint: StringResource) : DialogStep {
    IDENTITY(Res.string.new_patient_step_identity, Res.string.new_patient_step_identity_hint),
    CONTACT(Res.string.new_patient_step_contact, Res.string.new_patient_step_contact_hint),
}

@Preview
@Composable
private fun StepDialogPreview() {
    MaterialTheme {
        StepDialog(
            title = stringResource(Res.string.patients_create), flow = remember { StepFlow(PreviewStep.CONTACT) },
            steps = PreviewStep.entries, invalid = emptySet(),
            saveLabel = stringResource(Res.string.new_patient_save), saving = false, onCancel = {}, onSave = {},
        ) {
            OutlinedTextField("", {}, label = { Text(stringResource(Res.string.new_patient_phone)) }, modifier = Modifier.fillMaxWidth())
        }
    }
}
