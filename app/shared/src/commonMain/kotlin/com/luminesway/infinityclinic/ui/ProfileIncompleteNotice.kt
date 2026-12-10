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
 * One outlined line saying what the signed-in professional's profile lacks to prescribe and issue certificates (R-42),
 * with «Completar perfil» to fix it. Not a card: it sits above the content it gates, without pushing it away.
 *
 * Shown in Historia clínica above the consultations and on Inicio for health staff who aren't the administrator
 * (the administrator gets the same step in «Primeros pasos» instead).
 *
 * @param gaps what is missing; the caller shows the notice only when it isn't empty.
 * @param onOpenProfile runs on «Completar perfil»; the caller opens Mi perfil.
 */
@Composable
fun ProfileIncompleteNotice(gaps: Set<IssuerGap>, onOpenProfile: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.profile_incomplete_notice, issuerGapsText(gaps)),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenProfile) { Text(stringResource(Res.string.profile_incomplete_action)) }
        }
    }
}

@Preview
@Composable
private fun ProfileIncompleteNoticePreview() = MaterialTheme {
    ProfileIncompleteNotice(setOf(IssuerGap.CEDULA, IssuerGap.ACESS_REGISTRATION), onOpenProfile = {})
}
