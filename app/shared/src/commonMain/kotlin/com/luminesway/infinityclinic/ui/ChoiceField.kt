package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A read-only outlined field that opens a menu of [options]: picking one from a short, fixed list.
 *
 * Use it for a handful of choices known in advance (a branch, a province, a professional, a day of the week). For
 * free text with suggestions, such as a diagnosis, use [DiagnosisPicker]; for a date, [DateField]. The space below
 * it is kept for [error] even when there is none, so a form doesn't jump when one appears.
 *
 * @param value the chosen option, or null while none is chosen (the field shows empty).
 * @param text how each option reads, in the field and in the menu.
 * @param onValueChange runs with the option picked; the menu then closes.
 * @param error shown in the error color below the field, which turns red.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceField(
    value: T?,
    options: List<T>,
    text: @Composable (T) -> String,
    onValueChange: (T) -> Unit,
    label: StringResource,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = value?.let { text(it) }.orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            singleLine = true,
            isError = error != null,
            supportingText = { Text(error.orEmpty()) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(text(option)) }, onClick = { onValueChange(option); open = false })
            }
        }
    }
}

@Preview
@Composable
private fun ChoiceFieldPreview() {
    MaterialTheme { ChoiceField("Centro", listOf("Centro", "Sur"), { it }, {}, Res.string.agenda_branch) }
}
