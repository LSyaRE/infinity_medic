package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview

/**
 * Centered empty state: icon in a soft disc, a title, one line of guidance and, when something can be done, the
 * button that does it.
 *
 * Use [action] only when the page has no primary action of its own (an error's «Reintentar», «Editar clínica» in an
 * Equipo without branches); it is an [OutlinedButton], so the page's filled button stays the only filled one. When
 * the page already has the action («Nueva consulta», «Nuevo paciente»), leave [action] out and let [body] point to it.
 * Where nothing can be done (reception looking at a clinical list), there is no action and [body] says why it's empty.
 *
 * @param body one sentence that leads somewhere: the page action to use, or why the list is empty. Never a dead end.
 * @param action the button under [body], usually `OutlinedButton { Text(…) }`; null draws nothing there.
 */
@Composable
fun EmptyState(
    icon: DrawableResource,
    title: StringResource,
    body: StringResource,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.widthIn(max = 360.dp),
    ) {
        Box(
            Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

/** The error state of a list that failed to load, with «Reintentar» as its action. */
@Composable
fun RetryEmptyState(title: StringResource, body: StringResource, onRetry: () -> Unit, modifier: Modifier = Modifier) =
    EmptyState(Res.drawable.ic_cloud_off, title, body, modifier) {
        OutlinedButton(onClick = onRetry) { Text(stringResource(Res.string.server_retry)) }
    }

@Preview
@Composable
private fun EmptyStatePreview() = MaterialTheme {
    RetryEmptyState(Res.string.agenda_error_title, Res.string.agenda_error_body, onRetry = {})
}
