package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.consultation_correct_hint
import com.luminesway.infinityclinic.resources.consultation_plan
import com.luminesway.infinityclinic.resources.consultation_reason
import com.luminesway.infinityclinic.resources.ic_info
import com.luminesway.infinityclinic.resources.review_correct_later
import com.luminesway.infinityclinic.resources.review_locked
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The last step of every form that stores a clinical record (R-12): what will be stored, read-only, under a note
 * that it can't be edited once saved and how a mistake is corrected.
 *
 * Use it as the final step of a [StepDialog] with `review = true` (consultation, prescription, consent) or as the
 * second state of a short dialog (rest certificate, exam order); the save button beside it names the consequence.
 * Blank values are left out ([LabeledValue]), and a label's trailing «*» (the form's "required" mark) is dropped.
 * The note has an icon and words, never color alone.
 *
 * @param values the record's fields as label and value, in the form's order.
 * @param correctionHint for a correction or replacement: what happens to the original (saved as a new version, the
 *   original kept); null for a new record, which says how corrections work instead.
 */
@Composable
fun ReviewStep(values: List<Pair<StringResource, String?>>, modifier: Modifier = Modifier, correctionHint: String? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp)) {
                Icon(painterResource(Res.drawable.ic_info), null, Modifier.size(ButtonDefaults.IconSize), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(Res.string.review_locked) + " " + (correctionHint ?: stringResource(Res.string.review_correct_later)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        values.forEach { (label, value) -> LabeledValue(stringResource(label).removeSuffix("*"), value) }
    }
}

@Preview
@Composable
private fun ReviewStepPreview() {
    MaterialTheme {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
            ReviewStep(listOf(Res.string.consultation_reason to "Dolor de garganta", Res.string.consultation_plan to "Reposo e hidratación"))
            ReviewStep(
                listOf(Res.string.consultation_reason to "Dolor de garganta"),
                correctionHint = stringResource(Res.string.consultation_correct_hint),
            )
        }
    }
}
