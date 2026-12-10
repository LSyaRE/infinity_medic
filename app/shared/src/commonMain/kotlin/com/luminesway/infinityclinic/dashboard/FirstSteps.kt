package com.luminesway.infinityclinic.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.consultations.issuerGaps
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.focusRing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The steps of «Primeros pasos», in the order a new administrator should take them. */
enum class FirstStep(val label: StringResource) {
    /** R-42: cédula, profession and ACESS registration, so the administrator can prescribe and certify. */
    PROFILE(Res.string.onboarding_profile),
    /** R-50: every branch has its address and its ACESS permit date. */
    BRANCHES(Res.string.onboarding_branches),
    TEAM(Res.string.onboarding_team),
    SCHEDULE(Res.string.onboarding_schedule),
    PATIENT(Res.string.onboarding_patient),
}

/**
 * O3: which [FirstStep]s are done, from data the app already has: the [profile], the [clinic]'s branches, its team
 * ([members], the administrator [me] doesn't count), the agenda's [schedules] and whether the clinic has a patient.
 * Null means "not loaded yet" and counts as not done; the card waits for everything before showing (see [FirstStepsCard]).
 */
internal fun firstStepsDone(
    profile: Profile?,
    clinic: Clinic,
    me: String,
    members: List<Member>?,
    schedules: List<ProfessionalSchedule>?,
    hasPatient: Boolean?,
): Set<FirstStep> = buildSet {
    if (profile != null && profile.issuerGaps().isEmpty()) add(FirstStep.PROFILE)
    if (clinic.branches.isNotEmpty() && clinic.branches.all { it.address.isNotBlank() && it.permitExpiresOn != null }) add(FirstStep.BRANCHES)
    if (members.orEmpty().any { !it.email.equals(me, ignoreCase = true) }) add(FirstStep.TEAM)
    if (schedules.orEmpty().any { it.hours.isNotEmpty() }) add(FirstStep.SCHEDULE)
    if (hasPatient == true) add(FirstStep.PATIENT)
}

/**
 * «Primeros pasos» on Inicio (O3): the clinic administrator's five setup steps, each ticked by itself from real data,
 * each row opening the place where it is done. Outlined, no shadow, like the dashboard's other cards.
 *
 * The caller shows it only for the administrator, while some step is pending and it wasn't hidden on this device.
 *
 * @param done the steps already done ([firstStepsDone]); done rows keep their place, with a check, and still open.
 * @param onOpen runs when a row is pressed, with its step.
 * @param onHide runs on «Ocultar»; the caller remembers it per clinic on this device.
 */
@Composable
fun FirstStepsCard(done: Set<FirstStep>, onOpen: (FirstStep) -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(modifier.fillMaxWidth(), border = BorderStroke(1.dp, colors.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.onboarding_title, done.size, FirstStep.entries.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onHide) { Text(stringResource(Res.string.onboarding_hide)) }
        }
        Column(Modifier.padding(bottom = 8.dp)) {
            FirstStep.entries.forEach { step ->
                val isDone = step in done
                val label = stringResource(step.label)
                val spoken = stringResource(if (isDone) Res.string.onboarding_step_done else Res.string.onboarding_step_pending, label)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .focusRing(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button) { onOpen(step) }
                        .semantics(mergeDescendants = true) { contentDescription = spoken }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isDone) {
                        Box(Modifier.size(24.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(painterResource(Res.drawable.ic_check), contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
                        }
                    } else {
                        Box(Modifier.size(24.dp).border(2.dp, colors.outline, CircleShape))
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isDone) colors.onSurfaceVariant else colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Preview
@Composable
private fun FirstStepsCardPreview() = MaterialTheme {
    FirstStepsCard(setOf(FirstStep.PROFILE, FirstStep.BRANCHES), onOpen = {}, onHide = {})
}
