package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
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
 * A modal form split in short steps: title, a stepper of numbered circles, «Paso n de m · …» with a one-line hint, the
 * step's fields, then Cancelar on the left and Volver / Siguiente on the right.
 *
 * Use it for long forms (new patient, consultation, prescription, consent) so they never show a wall of fields; a
 * short form is a plain dialog. [flow] holds the current step; [invalid] says which steps have errors right now.
 *
 * The dialog keeps one height on every step (the window's, up to 720dp), so the buttons never jump: only the fields
 * scroll, and the buttons stay at the bottom. Where the height is short for the text size (a landscape phone, 200%
 * text), the title, stepper and step hint scroll with the fields too, so the fields stay reachable; [header] and the
 * buttons stay put. Below 480dp of width the buttons stack: the filled one full width on top, then Cancelar at the
 * start and Volver (and the early save) as text buttons at the end. The circles jump to any step before
 * the first invalid one (a correction, valid from the start, can go anywhere). Volver is hidden on the first step; on the
 * last one Siguiente becomes a [LoadingButton] with [saveLabel], which saves only when every step is valid and
 * otherwise opens the first one with errors. With [review] the last step is a [ReviewStep] and the button before it
 * reads «Revisar». There is exactly one filled button, the step's way forward. A click outside doesn't close it, so
 * typed data isn't lost; Esc and Cancelar call [onCancel]. Ctrl/⌘+Enter presses the filled button.
 * While [saving], every other button and the stepper are disabled and Esc does nothing, so the form can't change or
 * close under a save in flight. A failed save shows as [error] (a [DialogError]) right above the buttons.
 *
 * @param steps the steps in order; may change while open (the new patient's representative step).
 * @param saveLabel the save button, naming the consequence ("Guardar consulta", "Emitir receta").
 * @param saving true while the save runs: the save button shows a spinner and is disabled.
 * @param onCancel runs on Cancelar, Esc or Back (not while [saving]). Ask before discarding typed data here
 *   ([DiscardDialog]).
 * @param onSave runs when the save button is pressed and no step is [invalid].
 * @param error why the last save failed (`save_failed_offline`, `save_rejected` or a specific refusal); null for none.
 * @param saveFromFirstStep before the last step, a text save button shows beside Siguiente once the first step is
 *   valid; the other steps are optional (new patient).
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
    error: String? = null,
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
    // P3: the early save is a secondary button, shown only once it can save.
    val earlySave = saveFromFirstStep && !isLast && steps.first() !in invalid
    // A7: Ctrl/⌘+Enter presses the filled button: Siguiente / Revisar, or the save on the last step.
    val primary = {
        if (!saving) { if (isLast) save() else flow.next(steps, invalid) }
    }
    Dialog(
        onDismissRequest = { if (!saving) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            // A5: above the keyboard where the dialog doesn't resize for it (iOS), so the focused field scrolls into view.
            modifier = modifier.onSubmitShortcut(primary).imePadding().padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 720.dp).fillMaxHeight(),
        ) {
            // Only the fields scroll: the title, the steps, [header] and the buttons stay in sight, unless the height
            // is short for the text size (P6), when the title, steps and hint scroll with the fields.
            BoxWithConstraints(Modifier.padding(24.dp)) {
            val short = maxHeight / LocalDensity.current.fontScale < ShortDialogHeight
            Column {
                val intro = @Composable {
                    DialogTitle(title)
                    Spacer(Modifier.height(12.dp))
                    Stepper(
                        steps, index, if (saving) -1 else reachable, flow, invalid,
                        caption = stringResource(Res.string.wizard_step, index + 1, steps.size, stringResource(step.title)),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(step.hint).let { if (step.optional) stringResource(Res.string.step_optional, it) else it },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                }
                if (!short) intro()
                header() // R-43: the allergies stay in sight even when the rest scrolls
                val scroll = remember(step) { ScrollState(0) }
                // P5: a hairline where fields scroll under the fixed parts, so a cut field reads as scrolled, not broken.
                if (scroll.canScrollBackward) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(top = 8.dp)) {
                    if (short) intro()
                    content()
                }
                if (scroll.canScrollForward) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(16.dp))
                if (error != null) {
                    DialogError(error)
                    Spacer(Modifier.height(12.dp))
                }
                StepButtons(
                    showBack = index > 0,
                    isLast = isLast,
                    nextLabel = stringResource(if (review && index == steps.lastIndex - 1) Res.string.review_action else Res.string.action_next),
                    earlySave = earlySave,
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
}

/**
 * The step list as a compact stepper: one numbered circle per step joined by
 * short lines (a progress bar instead where a 48dp target per step doesn't fit, or below 300dp); the current one filled, a ✓ on left valid steps, ⚠ in the error color on ones with errors shown. Each
 * circle is a 48dp target, names its step to screen readers and in a tooltip, and jumps to it while [reachable].
 * [caption] («Paso n de m · …») goes under it; with the progress bar, which can't mark steps, it also says how many
 * steps have errors, with a warning icon in the error color.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <S : DialogStep> Stepper(steps: List<S>, index: Int, reachable: Int, flow: StepFlow<S>, invalid: Set<S>, caption: String) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // P12: where a 48dp target per step doesn't fit (a narrow phone), a progress bar instead; «Paso n de m · …»
    // under it already says where you are, and Volver / Siguiente move.
    if (maxWidth < CompactStepperWidth || maxWidth < 48.dp * steps.size + 8.dp * (steps.size - 1)) {
        val progress = stringResource(Res.string.step_progress, index + 1, steps.size)
        val errors = steps.withIndex().count { (i, s) -> i != index && flow.showsErrors(s) && s in invalid }
        Column {
            LinearProgressIndicator(
                progress = { (index + 1f) / steps.size },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { contentDescription = progress },
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(verticalArrangement = Arrangement.Center) {
                Text(caption, style = MaterialTheme.typography.titleMedium)
                if (errors > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(" · ", style = MaterialTheme.typography.titleMedium)
                    Icon(painterResource(Res.drawable.ic_warning), null, Modifier.size(16.dp), tint = colors.error)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        pluralStringResource(Res.plurals.step_errors_count, errors, errors),
                        style = MaterialTheme.typography.titleMedium, color = colors.error,
                    )
                }
            }
        }
        return@BoxWithConstraints
    }
    Column {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, s ->
            if (i > 0) Box(Modifier.weight(1f).height(1.dp).background(colors.outlineVariant))
            val current = i == index
            val errors = !current && flow.showsErrors(s) && s in invalid
            val done = !current && flow.showsErrors(s) && s !in invalid
            val enabled = i <= reachable
            val title = stringResource(s.title)
            val label = stringResource(Res.string.step_indicator, i + 1, title)
            val state = stringResource(
                when {
                    current -> Res.string.step_state_current
                    errors -> Res.string.step_state_errors
                    done -> Res.string.step_state_done
                    else -> Res.string.step_state_pending
                },
            )
            val tint = when {
                errors -> colors.error
                done -> colors.primary
                else -> colors.onSurfaceVariant
            }.let { if (enabled) it else it.copy(alpha = 0.38f) }
            WithTooltip(title) {
                Box(
                    Modifier.size(48.dp).focusRing()
                        .clickable(enabled = enabled && !current, role = Role.Button) { flow.jump(s) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = label
                            stateDescription = state
                            selected = current
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape)
                            .then(
                                if (current) Modifier.background(colors.primary)
                                else Modifier.border(1.dp, if (errors) colors.error else tint, CircleShape),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            errors -> Icon(painterResource(Res.drawable.ic_warning), null, Modifier.size(16.dp), tint = tint)
                            done -> Icon(painterResource(Res.drawable.ic_check), null, Modifier.size(16.dp), tint = tint)
                            else -> Text(
                                "${i + 1}", style = MaterialTheme.typography.labelMedium,
                                color = if (current) colors.onPrimary else tint,
                            )
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(caption, style = MaterialTheme.typography.titleMedium)
    }
    }
}

/** Below this content width the [Stepper] is a progress bar, whatever the number of steps. */
private val CompactStepperWidth = 300.dp

/** Below this height (in 100%-text dp) the title, stepper and hint of a [StepDialog] scroll with the fields (P6). */
private val ShortDialogHeight = 480.dp

/**
 * One filled button, the step's way forward: Siguiente / Revisar, or the save on the last step ([isLast]). From 480dp:
 * Cancelar left; Volver, the [earlySave] and the filled one right. Narrower (P4): the filled one full width on top,
 * then Cancelar at the start and Volver and the early save as text buttons at the end. While [saving] only the save
 * button's spinner moves: the rest are disabled.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepButtons(
    showBack: Boolean,
    isLast: Boolean,
    nextLabel: String,
    earlySave: Boolean,
    saveLabel: String,
    saving: Boolean,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSave: () -> Unit,
) {
    val idle = !saving
    val cancel = @Composable { TextButton(onClick = onCancel, enabled = idle) { Text(stringResource(Res.string.action_cancel)) } }
    val early = @Composable {
        if (earlySave) LoadingButton(saveLabel, loading = saving, onClick = onSave, colors = ButtonDefaults.textButtonColors())
    }
    val main = @Composable { m: Modifier ->
        if (isLast) LoadingButton(saveLabel, loading = saving, onClick = onSave, modifier = m)
        else Button(onClick = onNext, enabled = idle, modifier = m) { Text(nextLabel) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                cancel()
                Spacer(Modifier.weight(1f))
                if (showBack) OutlinedButton(onClick = onBack, enabled = idle) { Text(stringResource(Res.string.action_back)) }
                early()
                main(Modifier)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                main(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    cancel()
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        if (showBack) TextButton(onClick = onBack, enabled = idle) { Text(stringResource(Res.string.action_back)) }
                        early()
                    }
                }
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
