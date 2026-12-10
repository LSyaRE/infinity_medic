package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.auth.isTotpShape
import com.luminesway.infinityclinic.auth.normalizeMfaCode
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.mfa_code
import com.luminesway.infinityclinic.resources.mfa_code_or_recovery
import org.jetbrains.compose.resources.stringResource

/**
 * A full-width field for a code of the second factor (R-24): the six digits of the authenticator app or, with
 * [acceptsRecovery], also a recovery code (`xxxxx-xxxxx`). Every place that asks for a code uses it: sign-in, enrolling,
 * removing it and the desktop's sync.
 *
 * Without [acceptsRecovery] it shows the number keyboard and calls [onComplete] as soon as six digits are typed, so
 * nobody has to press a button; with it, the text keyboard and [onComplete] only from the keyboard's Done key.
 *
 * @param onComplete submits the code: on the sixth digit (app codes only) or on the keyboard's Done key.
 * @param supportingText the error under the field, or null for none.
 */
@Composable
fun MfaCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
    acceptsRecovery: Boolean = false,
    supportingText: String? = null,
    isError: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { typed ->
            onValueChange(typed)
            if (!acceptsRecovery && typed != value && isTotpShape(normalizeMfaCode(typed))) onComplete()
        },
        label = { Text(stringResource(if (acceptsRecovery) Res.string.mfa_code_or_recovery else Res.string.mfa_code)) },
        supportingText = supportingText?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (acceptsRecovery) KeyboardType.Ascii else KeyboardType.NumberPassword,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = { onComplete() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Preview
@Composable
private fun MfaCodeFieldPreview() {
    MfaCodeField(value = "123 4", onValueChange = {}, onComplete = {})
}
