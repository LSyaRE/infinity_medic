package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.certificate_needs_diagnosis
import com.luminesway.infinityclinic.resources.consultation_verb_certificate
import com.luminesway.infinityclinic.resources.consultation_verb_prescribe
import com.luminesway.infinityclinic.resources.ic_description
import com.luminesway.infinityclinic.resources.ic_pharmacy
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * One verb of [DocumentActions]: a document that can be issued from a consultation, with its icon. With a
 * [disabledReason] it is drawn disabled and says why (tooltip and screen readers), so it never just greys out.
 */
class DocumentAction(val label: StringResource, val icon: DrawableResource, val disabledReason: String? = null, val onClick: () -> Unit)

/**
 * The verbs of a consultation, «Recetar · Certificado · Consentimiento · Exámenes», as a wrapping row of icon + text
 * buttons: what can be issued from it.
 *
 * Use it on the consultation card and wherever the next step after a consultation is offered (the «Consulta guardada ·
 * ¿Qué sigue?» line of the card just saved). The caller decides each verb: left out of [actions] when the viewer's
 * role can never use it (R-21: hide, don't disable), present with [DocumentAction.disabledReason] when the profile
 * can't use it yet (R-42) or the consultation lacks something (a certificate without a diagnosis, R-44). Nothing is
 * drawn without actions. The row is pulled back by the buttons' own padding, so the first label lines up with the text
 * above it.
 *
 * @param actions the verbs, in display order.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentActions(actions: List<DocumentAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    FlowRow(modifier.offset(x = (-12).dp)) {
        actions.forEach { action ->
            val reason = action.disabledReason
            val label = stringResource(action.label)
            val button = @Composable {
                TextButton(
                    onClick = action.onClick,
                    enabled = reason == null,
                    contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
                    modifier = if (reason == null) Modifier else Modifier.semantics { contentDescription = "$label. $reason" },
                ) {
                    Icon(painterResource(action.icon), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(label)
                }
            }
            if (reason == null) button() else WithTooltip(reason, button)
        }
    }
}

@Preview
@Composable
private fun DocumentActionsPreview() {
    MaterialTheme {
        DocumentActions(
            listOf(
                DocumentAction(Res.string.consultation_verb_prescribe, Res.drawable.ic_pharmacy) {},
                DocumentAction(Res.string.consultation_verb_certificate, Res.drawable.ic_description, stringResource(Res.string.certificate_needs_diagnosis)) {},
            ),
        )
    }
}
