package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_cancel
import com.luminesway.infinityclinic.resources.ic_event
import com.luminesway.infinityclinic.resources.new_patient_birth_date
import com.luminesway.infinityclinic.resources.new_patient_date_ok
import com.luminesway.infinityclinic.resources.new_patient_pick_date
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/**
 * A read-only text field showing a day (dd/mm/yyyy) that opens the Material date picker when clicked.
 *
 * Use it for every date the user enters (birth date, ACESS permit expiry, start of rest, day of a visit), so a date is
 * always a real one and never typed by hand. The supporting line is always reserved, so a message appearing doesn't
 * push the fields below.
 *
 * Days outside [min]..[max] can't be picked, but a [value] already outside them is still shown as it is: the caller's
 * validation says what is wrong. Cancelling the picker keeps [value].
 *
 * @param value the day shown; null leaves the field empty.
 * @param onValueChange called with the day picked, when the picker is confirmed.
 * @param error drawn under the field in the error color; wins over [supporting].
 * @param supporting a hint under the field when there is no [error].
 * @param min the first day that can be picked, or null for no limit.
 * @param max the last day that can be picked, or null for no limit (pass today for dates that can't be in the future).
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
    val clicks = remember { MutableInteractionSource() }
    LaunchedEffect(clicks) { clicks.interactions.collect { if (it is PressInteraction.Release) picking = true } }
    OutlinedTextField(
        value = value?.display().orEmpty(),
        onValueChange = {},
        readOnly = true,
        interactionSource = clicks,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = { Text(error ?: supporting.orEmpty()) },
        trailingIcon = {
            IconButton(onClick = { picking = true }) {
                Icon(painterResource(Res.drawable.ic_event), stringResource(Res.string.new_patient_pick_date))
            }
        },
        modifier = modifier,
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
                    state.selectedDateMillis?.let { onValueChange(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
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
