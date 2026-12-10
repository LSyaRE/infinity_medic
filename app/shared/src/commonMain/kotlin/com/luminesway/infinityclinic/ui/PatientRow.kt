package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.ic_person_add
import com.luminesway.infinityclinic.resources.search_add_named
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * One patient in a list: initials avatar, name and a muted line under it; the whole row opens or picks them.
 *
 * Use it wherever patients are listed to choose one: the patients table, the list beside an open record, the search
 * palette and the booking dialog's patient picker. R-08: the name is [PatientSummary.displayLabel], so a catastrophic
 * patient shows by document and «#». For the open patient's title use [PatientBand] instead.
 *
 * @param onClick called when the row is clicked or activated from the keyboard.
 * @param supporting the line under the name (document by default; the table adds the branch); null for none.
 * @param selected null for a plain row; true/false where one row is the current one (the open patient, the option
 *   ↑/↓ highlighted): it is then drawn on `secondaryContainer` and announced as selected.
 * @param shape the row's outline: rounded in free lists, `RectangleShape` inside the outlined table.
 * @param trailing what follows the name at the end of the row (age and ⋮ columns, the «Enter» key hint).
 */
@Composable
fun PatientRow(
    patient: PatientSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = patient.document,
    selected: Boolean? = null,
    shape: Shape = MaterialTheme.shapes.medium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val on = selected == true
    Row(
        modifier.fillMaxWidth()
            .background(if (on) colors.secondaryContainer else Color.Transparent, shape)
            .clickableRow(onClick, shape = shape, selected = selected)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InitialsAvatar(patient.initials, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                patient.displayLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (on) colors.onSecondaryContainer else colors.onSurface,
            )
            if (!supporting.isNullOrEmpty()) {
                Text(
                    supporting, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}

/**
 * «Agregar nuevo paciente «…»»: the last option of a patient search, so a name that isn't found is registered from
 * there. Drawn like a [PatientRow] (a person-add icon in the avatar's place) and selected the same way.
 *
 * @param name what was typed; the new-patient form opens prefilled with it.
 * @param onClick opens the new-patient form.
 * @param trailing as in [PatientRow].
 */
@Composable
fun AddPatientOption(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val on = selected == true
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier.fillMaxWidth()
            .background(if (on) colors.secondaryContainer else Color.Transparent, shape)
            .clickableRow(onClick, shape = shape, selected = selected)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (on) colors.onSecondaryContainer else colors.primary
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(Res.drawable.ic_person_add), null, Modifier.size(20.dp), tint = content)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(Res.string.search_add_named, name),
            style = MaterialTheme.typography.bodyLarge, color = if (on) colors.onSecondaryContainer else colors.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), // P5: two lines, so the typed name shows
        )
        trailing()
    }
}

/**
 * The keys of a list of options under a search field: ↓/↑ move the highlight (wrapping around) and Enter picks the
 * highlighted one. Put it on the field's container; it does nothing with an empty list.
 *
 * @param count how many options there are.
 * @param current the highlighted option's index.
 * @param onHighlight called with the new index when ↑/↓ move it.
 * @param onPick called with [current] on Enter.
 */
fun Modifier.optionKeys(count: Int, current: Int, onHighlight: (Int) -> Unit, onPick: (Int) -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || count == 0) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionDown -> { onHighlight((current + 1) % count); true }
            Key.DirectionUp -> { onHighlight((current - 1 + count) % count); true }
            Key.Enter, Key.NumPadEnter -> { onPick(current); true }
            else -> false
        }
    }

@Preview
@Composable
private fun PatientRowPreview() {
    MaterialTheme {
        Column {
            PatientRow(PatientSummary("Mora", "Lucía", "0912345678", LocalDate(1990, 4, 2)), onClick = {}, selected = true)
            PatientRow(PatientSummary("Paredes", "Andrés", "1712345678", LocalDate(1984, 11, 20)), onClick = {}, selected = false)
            AddPatientOption("Ana Torres", onClick = {}, selected = false)
        }
    }
}
