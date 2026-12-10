package com.luminesway.infinityclinic.ui

import com.luminesway.infinityclinic.patients.display
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.AppointmentStatus
import com.luminesway.infinityclinic.resources.*
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** How each status reads on screen: always an icon and a word, never color alone. */
val AppointmentStatus.label: StringResource get() = when (this) {
    AppointmentStatus.SCHEDULED -> Res.string.appointment_status_scheduled
    AppointmentStatus.CONFIRMED -> Res.string.appointment_status_confirmed
    AppointmentStatus.IN_PROGRESS -> Res.string.appointment_status_in_progress
    AppointmentStatus.COMPLETED -> Res.string.appointment_status_completed
    AppointmentStatus.CANCELLED -> Res.string.appointment_status_cancelled
    AppointmentStatus.NO_SHOW -> Res.string.appointment_status_no_show
}

private val AppointmentStatus.icon: DrawableResource get() = when (this) {
    AppointmentStatus.SCHEDULED -> Res.drawable.ic_event
    AppointmentStatus.CONFIRMED, AppointmentStatus.COMPLETED -> Res.drawable.ic_check
    AppointmentStatus.IN_PROGRESS -> Res.drawable.ic_person
    AppointmentStatus.CANCELLED -> Res.drawable.ic_close
    AppointmentStatus.NO_SHOW -> Res.drawable.ic_warning
}

/** "08:20" from a local date-time. */
internal fun LocalDateTime.hhmm(): String = time.hhmm()

/** "08:20" from a time of day. */
internal fun LocalTime.hhmm(): String = toString().take(5)

/**
 * The width of the widest "HH:mm–HH:mm" in [style] at the current font scale, so names after a time column line up
 * whatever the hours. Used as a minimum: a longer text (with its date) still grows instead of being cut.
 */
@Composable
internal fun timeColumnWidth(style: TextStyle = MaterialTheme.typography.labelLarge): Dp {
    val measurer = rememberTextMeasurer()
    val width = remember(style, measurer) { measurer.measure("00:00–00:00", style).size.width }
    return with(LocalDensity.current) { width.toDp() }
}

/**
 * One appointment in a list: its time, the patient, who sees them and the status as an icon and a word.
 *
 * Use it wherever appointments are listed: the agenda, a patient's appointments section and the dashboard (F10). The
 * patient shows by [Appointment.patientLabel], which the server fills with their displayLabel (R-08: the document for
 * a catastrophic disease); the [Appointment.note] for reception (R-21, never clinical) goes on the second line.
 * Cancelled and missed appointments are struck through and dimmed, but stay readable. Narrower than 600dp it takes two
 * lines: time, status and ⋮ on the first, the patient and the professional · note below, so the name isn't cut short.
 *
 * @param showProfessional false where the professional is already known (their own agenda filtered to them).
 * @param showDate true where rows of different days share one list (a patient's appointments), so each shows its date.
 * @param actions what can be done with it now, in an [OverflowMenu]; nothing is drawn when empty.
 * @param onClick runs when the row is pressed; null makes the row inert.
 */
@Composable
fun AppointmentRow(
    appointment: Appointment,
    modifier: Modifier = Modifier,
    showProfessional: Boolean = true,
    showDate: Boolean = false,
    actions: List<MenuAction> = emptyList(),
    onClick: (() -> Unit)? = null,
) {
    val gone = appointment.status == AppointmentStatus.CANCELLED || appointment.status == AppointmentStatus.NO_SHOW
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val time: @Composable () -> Unit = {
        Text(
            (if (showDate) "${appointment.start.date.display()} · " else "") + "${appointment.start.hhmm()}–${appointment.end.hhmm()}",
            style = MaterialTheme.typography.labelLarge,
            color = if (gone) muted else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(min = timeColumnWidth()),
        )
    }
    val who: @Composable () -> Unit = {
        Text(
            appointment.patientLabel ?: appointment.document,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (gone) TextDecoration.LineThrough else null,
            color = if (gone) muted else MaterialTheme.colorScheme.onSurface,
        )
        val second = listOfNotNull(
            if (showProfessional) appointment.professionalName ?: appointment.professionalEmail else null,
            appointment.note,
            appointment.cancelReason?.takeIf { appointment.status == AppointmentStatus.CANCELLED },
        ).joinToString(" · ")
        if (second.isNotEmpty()) {
            Text(second, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickableRow(onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (maxWidth < TwoLineBelow) {
            // Narrow (agenda on a phone, the dashboard's column): the patient gets the whole second line instead of
            // being cut to a few letters between the time and the chip.
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    time()
                    Spacer(Modifier.weight(1f))
                    StatusChip(appointment.status)
                    OverflowMenu(actions)
                }
                who()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                time()
                Column(Modifier.weight(1f)) { who() }
                StatusChip(appointment.status)
                OverflowMenu(actions)
            }
        }
    }
}

/** Below this width of the row itself the row takes two lines (time and status, then the patient). */
private val TwoLineBelow = 600.dp

@Composable
private fun StatusChip(status: AppointmentStatus) {
    val active = status == AppointmentStatus.IN_PROGRESS || status == AppointmentStatus.CONFIRMED
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(status.icon), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(status.label), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Preview
@Composable
private fun AppointmentRowPreview() {
    val start = LocalDateTime(2027, 1, 4, 8, 20)
    MaterialTheme {
        Column {
            AppointmentRow(Appointment(1, "1700000001", "doc@c.com", start, LocalDateTime(2027, 1, 4, 8, 40), note = "Trae exámenes", patientLabel = "Torres Luis", professionalName = "Dra. Ana Ruiz"))
            AppointmentRow(Appointment(1, "1700000002", "doc@c.com", start, LocalDateTime(2027, 1, 4, 8, 40), status = AppointmentStatus.CANCELLED, cancelReason = "Llamó", patientLabel = "1700000002"))
        }
    }
}

@Preview
@Composable
private fun AppointmentRowNarrowPreview() {
    MaterialTheme {
        Box(Modifier.width(360.dp)) {
            AppointmentRow(
                Appointment(1, "1700000001", "doc@c.com", LocalDateTime(2027, 1, 4, 8, 20), LocalDateTime(2027, 1, 4, 8, 40), note = "Trae exámenes", patientLabel = "Torres Luis", professionalName = "Dra. Ana Ruiz"),
                actions = listOf(MenuAction(Res.string.action_edit) {}),
            )
        }
    }
}
