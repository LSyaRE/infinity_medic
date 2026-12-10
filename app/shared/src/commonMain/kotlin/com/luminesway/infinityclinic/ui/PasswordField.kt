package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.ic_visibility
import com.luminesway.infinityclinic.resources.ic_visibility_off
import com.luminesway.infinityclinic.resources.password_hide
import com.luminesway.infinityclinic.resources.password_show
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * A full-width, single-line password field with the password keyboard. The text is masked, and an eye
 * button at the end shows or hides it.
 *
 * Each field starts masked and remembers its own eye state, so showing the new password doesn't
 * reveal the current one in the same form.
 *
 * @param label what the password is for ("Current password", "New password").
 * @param supportingText the hint or error under the field. null leaves no space for it. Pass ""
 *   to keep the space when an error may appear later, so the form doesn't jump.
 * @param isError draws the field and [supportingText] in the error color.
 */
@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    isError: Boolean = false,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = supportingText?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            val action = stringResource(if (visible) Res.string.password_hide else Res.string.password_show)
            WithTooltip(action) {
                IconButton(onClick = { visible = !visible }) {
                    Icon(painterResource(if (visible) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility), contentDescription = action)
                }
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}
