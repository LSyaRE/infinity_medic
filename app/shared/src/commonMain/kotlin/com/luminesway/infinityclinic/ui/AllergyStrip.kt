package com.luminesway.infinityclinic.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.allergies_label
import com.luminesway.infinityclinic.resources.allergies_none_known
import com.luminesway.infinityclinic.resources.ic_check
import com.luminesway.infinityclinic.resources.allergies_not_recorded
import com.luminesway.infinityclinic.resources.ic_warning
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The patient's allergies as one always-visible line: what nobody prescribing or examining may miss (R-43).
 *
 * Use it wherever a clinical decision about one patient is taken: [PatientBand], the new-prescription dialog and the
 * consultation form. Only for the health chain (R-21): the caller leaves it out for everyone else.
 *
 * Three states, each with its own words and never color alone (H17):
 * - allergies recorded: an `errorContainer` strip with a warning icon and the word «Alergias:» before them;
 * - [noKnownAllergies]: a neutral `surfaceContainerHigh` strip with a check icon, «Sin alergias conocidas»: someone
 *   asked and there are none;
 * - neither: «Alergias no registradas» as a muted line: nothing recorded is not the same as none, and it must not
 *   look like a warning or like an answer.
 *
 * @param allergies the allergies as recorded (free text); blank or null when none were recorded.
 * @param noKnownAllergies the record says the patient has no known allergies; ignored if [allergies] are recorded.
 */
@Composable
fun AllergyStrip(allergies: String?, noKnownAllergies: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val text = allergies?.trim().orEmpty()
    if (text.isEmpty() && !noKnownAllergies) {
        Text(
            stringResource(Res.string.allergies_not_recorded),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = modifier,
        )
        return
    }
    val recorded = text.isNotEmpty()
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (recorded) colors.errorContainer else colors.surfaceContainerHigh,
        contentColor = if (recorded) colors.onErrorContainer else colors.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (recorded) Res.drawable.ic_warning else Res.drawable.ic_check),
                contentDescription = null, Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (!recorded) AnnotatedString(stringResource(Res.string.allergies_none_known)) else buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stringResource(Res.string.allergies_label)) }
                    append(" ")
                    append(text)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Preview
@Composable
private fun AllergyStripPreview() {
    MaterialTheme {
        androidx.compose.foundation.layout.Column {
            AllergyStrip("Penicilina, AINE", noKnownAllergies = false)
            AllergyStrip(null, noKnownAllergies = true, Modifier.padding(top = 12.dp))
            AllergyStrip(null, noKnownAllergies = false, Modifier.padding(top = 12.dp))
        }
    }
}
