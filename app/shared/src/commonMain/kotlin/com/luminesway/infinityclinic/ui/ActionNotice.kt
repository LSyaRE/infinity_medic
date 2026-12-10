package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.consultations.IssuerGap
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.stringResource

/** R-42: what the profile lacks to issue, as «cédula válida, registro ACESS»; empty when nothing is missing. */
@Composable
internal fun issuerGapsText(gaps: Set<IssuerGap>): String =
    IssuerGap.entries.filter { it in gaps }.map {
        stringResource(
            when (it) {
                IssuerGap.NAME -> Res.string.issuer_gap_name
                IssuerGap.CEDULA -> Res.string.issuer_gap_cedula
                IssuerGap.ACESS_REGISTRATION -> Res.string.issuer_gap_acess
                IssuerGap.PROFESSION -> Res.string.issuer_gap_profession
            },
        )
    }.joinToString(", ")

/**
 * One outlined line: something the signed-in person should set up, with the button that goes to do it. Not a card:
 * it sits above the content it gates, without pushing it away.
 *
 * Use it on Inicio and above a section for a missing setup step of the person's own (profile, schedule). For the
 * administrator's whole setup use «Primeros pasos» instead; for an error use [DialogError].
 *
 * @param text what is missing and why it matters, one sentence.
 * @param action the verb of the button («Completar perfil», «Configurar horario»).
 * @param onAction runs on the button; the caller opens the place where it is done.
 */
@Composable
fun ActionNotice(text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/**
 * The [ActionNotice] of an incomplete professional profile (R-42): what it lacks to prescribe and issue certificates,
 * with «Completar perfil». Shown in Historia clínica above the consultations and on Inicio for health staff who aren't
 * the administrator (the administrator gets the same step in «Primeros pasos» instead).
 *
 * @param gaps what is missing; the caller shows the notice only when it isn't empty.
 * @param onOpenProfile runs on «Completar perfil»; the caller opens Mi perfil.
 */
@Composable
fun ProfileIncompleteNotice(gaps: Set<IssuerGap>, onOpenProfile: () -> Unit, modifier: Modifier = Modifier) =
    ActionNotice(
        stringResource(Res.string.profile_incomplete_notice, issuerGapsText(gaps)), stringResource(Res.string.profile_incomplete_action),
        onOpenProfile, modifier,
    )

@Preview
@Composable
private fun ActionNoticePreview() = MaterialTheme {
    ProfileIncompleteNotice(setOf(IssuerGap.CEDULA, IssuerGap.ACESS_REGISTRATION), onOpenProfile = {})
}
