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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.allergies_label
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
 * With allergies it is an `errorContainer` strip with a warning icon and the word «Alergias:» before them, so it never
 * relies on color alone. Blank or null reads «Alergias no registradas» as a muted line: nothing recorded is not the
 * same as no allergies, and it must not look like a warning.
 *
 * @param allergies the allergies as recorded (free text); blank or null when none were recorded.
 */
@Composable
fun AllergyStrip(allergies: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val text = allergies?.trim().orEmpty()
    if (text.isEmpty()) {
        Text(
            stringResource(Res.string.allergies_not_recorded),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = modifier,
        )
        return
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(Res.drawable.ic_warning), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(8.dp))
            Text(
                buildAnnotatedString {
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
            AllergyStrip("Penicilina, AINE")
            AllergyStrip(null, Modifier.padding(top = 12.dp))
        }
    }
}
