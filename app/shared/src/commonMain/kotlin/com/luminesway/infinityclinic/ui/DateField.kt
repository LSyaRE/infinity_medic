package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_cancel
import com.luminesway.infinityclinic.resources.date_after_max
import com.luminesway.infinityclinic.resources.date_before_min
import com.luminesway.infinityclinic.resources.date_invalid
import com.luminesway.infinityclinic.resources.date_placeholder
import com.luminesway.infinityclinic.resources.ic_event
import com.luminesway.infinityclinic.resources.new_patient_birth_date
import com.luminesway.infinityclinic.resources.new_patient_date_ok
import com.luminesway.infinityclinic.resources.new_patient_pick_date
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/** "17051990" (ddmmyyyy, as typed in a [DateField]) as a day; null if incomplete or not a real day. */
internal fun parseTypedDate(digits: String): LocalDate? =
    if (digits.length != 8 || !digits.all(Char::isDigit)) null
    else runCatching { LocalDate(digits.substring(4).toInt(), digits.substring(2, 4).toInt(), digits.substring(0, 2).toInt()) }.getOrNull()

private fun LocalDate.digits() = "${day.toString().padStart(2, '0')}${month.number.toString().padStart(2, '0')}$year"

/** Shows typed digits as dd/mm/yyyy: slashes after the day and the month. */
private object DateSlashes : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val d = text.text
        val out = buildString { d.forEachIndexed { i, c -> if (i == 2 || i == 4) append('/'); append(c) } }
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + (if (offset > 4) 2 else if (offset > 2) 1 else 0)
            override fun transformedToOriginal(offset: Int) = (offset - (if (offset > 5) 2 else if (offset > 2) 1 else 0)).coerceIn(0, d.length)
        })
    }
}

/**
 * A day (dd/mm/yyyy) typed as digits, slashes added on their own, or picked in the Material date picker from the
 * calendar button.
 *
 * Use it for every date the user enters (birth date, ACESS permit expiry, start of rest, day of a visit), so a date is
 * always a real one. The supporting line is always reserved, so a message appearing doesn't push the fields below.
 *
 * [onValueChange] only ever gets a real day inside [min]..[max]: a typed day that isn't one shows why in the
 * supporting line (in the error color), and leaving the field with it unfinished brings back [value]. Days outside
 * the range can't be picked either, but a [value] already outside them is still shown as it is: the caller's
 * validation says what is wrong. Cancelling the picker keeps [value].
 *
 * @param value the day shown; null leaves the field empty.
 * @param onValueChange called with the day typed or picked, once it is a real day within range.
 * @param error drawn under the field in the error color; wins over [supporting].
 * @param supporting a hint under the field when there is no [error].
 * @param min the first day accepted, or null for no limit.
 * @param max the last day accepted, or null for no limit (pass today for dates that can't be in the future).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    value: LocalDate?,
    onValueChange: (LocalDate) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    supporting: String? = null,
    min: LocalDate? = null,
    max: LocalDate? = null,
) {
    var picking by remember { mutableStateOf(false) }
    var digits by remember { mutableStateOf(value?.digits().orEmpty()) }
    // A new value from outside (the picker, the caller) replaces what is typed, unless it already says that day.
    LaunchedEffect(value) { if (parseTypedDate(digits) != value) digits = value?.digits().orEmpty() }
    val typed = parseTypedDate(digits)
    val typingError = when {
        digits.length < 8 -> null
        typed == null -> stringResource(Res.string.date_invalid)
        min != null && typed < min -> stringResource(Res.string.date_before_min, min.display())
        max != null && typed > max -> stringResource(Res.string.date_after_max, max.display())
        else -> null
    }
    OutlinedTextField(
        value = digits,
        onValueChange = { text ->
            digits = text.filter(Char::isDigit).take(8)
            parseTypedDate(digits)?.takeIf { (min == null || it >= min) && (max == null || it <= max) }?.let(onValueChange)
        },
        label = { Text(label) },
        placeholder = { Text(stringResource(Res.string.date_placeholder)) },
        singleLine = true,
        visualTransformation = DateSlashes,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = typingError != null || error != null,
        supportingText = { Text(typingError ?: error ?: supporting.orEmpty()) },
        trailingIcon = {
            IconButton(onClick = { picking = true }) {
                Icon(painterResource(Res.drawable.ic_event), stringResource(Res.string.new_patient_pick_date))
            }
        },
        // Leaving with an unfinished or rejected day brings back the last good one.
        modifier = modifier.onFocusChanged { if (!it.hasFocus && parseTypedDate(digits) != value) digits = value?.digits().orEmpty() },
    )
    if (picking) {
        // The picker works in UTC midnights; a LocalDate has no zone, so UTC both ways keeps the same day.
        val minMillis = min?.atStartOfDayIn(TimeZone.UTC)?.toEpochMilliseconds()
        val maxMillis = max?.atStartOfDayIn(TimeZone.UTC)?.toEpochMilliseconds()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value?.atStartOfDayIn(TimeZone.UTC)?.toEpochMilliseconds(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    (minMillis == null || utcTimeMillis >= minMillis) && (maxMillis == null || utcTimeMillis <= maxMillis)
                override fun isSelectableYear(year: Int) = (min == null || year >= min.year) && (max == null || year <= max.year)
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        val day = Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date
                        digits = day.digits()
                        onValueChange(day)
                    }
                    picking = false
                }) { Text(stringResource(Res.string.new_patient_date_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(Res.string.action_cancel)) } },
        ) { DatePicker(state) }
    }
}

@Preview
@Composable
private fun DateFieldPreview() {
    MaterialTheme {
        DateField(LocalDate(1990, 5, 17), {}, stringResource(Res.string.new_patient_birth_date))
    }
}
