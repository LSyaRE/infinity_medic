package com.luminesway.infinityclinic.patients

import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import demo1.app.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Minimal patient data the search shows. Filled by the backend once it exists. */
data class PatientSummary(val name: String, val document: String, val birthDate: LocalDate) {
    /** Age today, always derived from the birth date so it never goes stale. */
    val age: Int get() = ageOn(today())

    /** Completed years on [date]: one less if this year's birthday hasn't arrived yet. */
    fun ageOn(date: LocalDate): Int {
        val years = date.year - birthDate.year
        val birthdayPassed = date.month > birthDate.month ||
            (date.month == birthDate.month && date.day >= birthDate.day)
        return if (birthdayPassed) years else years - 1
    }

    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
}

private fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

private val ACCENTS = mapOf('á' to 'a', 'é' to 'e', 'í' to 'i', 'ó' to 'o', 'ú' to 'u', 'ü' to 'u', 'ñ' to 'n')

/** Lowercase and drop Spanish accents, so "lucia" finds "Lucía". */
internal fun foldForSearch(text: String): String = text.lowercase().map { ACCENTS[it] ?: it }.joinToString("")

/** True when the query appears in the patient's name (accent/case-insensitive) or document. */
internal fun PatientSummary.matches(query: String): Boolean {
    val q = foldForSearch(query.trim())
    return q.isEmpty() || foldForSearch(name).contains(q) || document.contains(q)
}

private const val SEARCH_KEY = "patient-search"

// The trigger and the palette are one element in two places: opening morphs the header control into the panel
// (it leaves the header, so search is never shown twice), closing morphs it back.
private val morphSpring = spring<Rect>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.morph(scope: AnimatedVisibilityScope, shape: androidx.compose.ui.graphics.Shape) =
    Modifier.sharedBounds(
        rememberSharedContentState(SEARCH_KEY),
        scope,
        boundsTransform = { _, _ -> morphSpring },
        clipInOverlayDuringTransition = OverlayClip(shape),
    )

/** Header control that opens the search palette, styled like an input (documentation-site search). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.SearchTrigger(open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Fixed-size slot so the header doesn't reflow while the control is away.
    Box(modifier.height(40.dp)) {
        AnimatedVisibility(!open, enter = fadeIn(), exit = fadeOut()) {
            SearchTriggerField(onClick, morph(this, MaterialTheme.shapes.medium).fillMaxSize())
        }
    }
}

/** Narrow-screen variant: a search icon that morphs into the palette the same way. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.SearchIconTrigger(open: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(!open, enter = fadeIn(), exit = fadeOut()) {
            IconButton(onClick = onClick, modifier = morph(this, CircleShape)) {
                Icon(painterResource(Res.drawable.ic_search), stringResource(Res.string.search_open))
            }
        }
    }
}

@Composable
private fun SearchTriggerField(onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier,
    ) {
        Row(Modifier.padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(Res.drawable.ic_search), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(Res.string.search_open),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            KeyHint(stringResource(Res.string.search_shortcut))
        }
    }
}

@Composable
private fun KeyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

private sealed interface SearchOption {
    data class Patient(val patient: PatientSummary) : SearchOption
    data class AddNew(val name: String) : SearchOption
}

/**
 * Full-window search palette: dimmed backdrop, input on top, options below.
 * When nothing matches, "Add new patient" is offered as an option. Enter picks the highlighted option,
 * ↑/↓ move, Esc or a click on the backdrop closes.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.SearchPalette(
    visible: Boolean,
    patients: List<PatientSummary>,
    onDismiss: () -> Unit,
    onPatientSelected: (PatientSummary) -> Unit,
    onAddPatient: (String) -> Unit,
) {
    val motion = tween<Float>(180, easing = FastOutSlowInEasing)
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier
                    .matchParentSize()
                    .animateEnterExit(enter = fadeIn(motion), exit = fadeOut(motion))
                    .background(Color.Black.copy(alpha = 0.5f))
                    // Click on the backdrop closes; no ripple on a scrim.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            )
            val top = if (maxWidth >= 600.dp) 96.dp else 16.dp
            Box(Modifier.padding(top = top, start = 16.dp, end = 16.dp)) {
                PalettePanel(
                    morph(this@AnimatedVisibility, MaterialTheme.shapes.large),
                    patients, onDismiss, onPatientSelected, onAddPatient,
                )
            }
        }
    }
}

@Composable
private fun PalettePanel(
    sharedBounds: Modifier,
    patients: List<PatientSummary>,
    onDismiss: () -> Unit,
    onPatientSelected: (PatientSummary) -> Unit,
    onAddPatient: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val trimmed = query.trim()
    // Empty query lists everyone (like a docs search's suggestions); typing filters by name or document.
    val matches = remember(trimmed, patients) {
        if (trimmed.isEmpty()) patients
        else patients.filter { it.matches(trimmed) }
    }
    val options = buildList {
        matches.forEach { add(SearchOption.Patient(it)) }
        if (trimmed.isNotEmpty()) add(SearchOption.AddNew(trimmed))
    }
    val current = selected.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    fun choose(option: SearchOption) = when (option) {
        is SearchOption.Patient -> onPatientSelected(option.patient)
        is SearchOption.AddNew -> onAddPatient(option.name)
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        modifier = sharedBounds
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .shadow(24.dp, MaterialTheme.shapes.large, ambientColor = Color.Black, spotColor = Color.Black)
            // Swallow clicks so they don't reach the backdrop.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Escape -> { onDismiss(); true }
                    Key.DirectionDown -> { if (options.isNotEmpty()) selected = (current + 1) % options.size; true }
                    Key.DirectionUp -> { if (options.isNotEmpty()) selected = (current - 1 + options.size) % options.size; true }
                    Key.Enter, Key.NumPadEnter -> { options.getOrNull(current)?.let(::choose); true }
                    else -> false
                }
            },
    ) {
        Column {
            Row(Modifier.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(Res.drawable.ic_search), null, tint = colors.primary)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            stringResource(Res.string.patients_search_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it; selected = 0 },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; selected = 0 }) {
                        Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.search_clear))
                    }
                } else {
                    // Clickable for touch screens, where there is no Esc key.
                    Box(Modifier.clickable(onClick = onDismiss).padding(4.dp)) {
                        KeyHint(stringResource(Res.string.search_esc))
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)

            if (options.isEmpty()) {
                Text(
                    stringResource(Res.string.search_palette_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp), contentPadding = PaddingValues(8.dp)) {
                    if (trimmed.isEmpty()) {
                        item {
                            Text(
                                stringResource(Res.string.search_section_patients),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    } else if (matches.isEmpty()) {
                        item {
                            Text(
                                stringResource(Res.string.patients_no_results, trimmed),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    itemsIndexed(options) { index, option ->
                        OptionRow(option, highlighted = index == current, onClick = { choose(option) })
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(option: SearchOption, highlighted: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (highlighted) colors.primaryContainer else Color.Transparent, MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (highlighted) colors.onPrimaryContainer else colors.onSurface
        when (option) {
            is SearchOption.Patient -> Column(Modifier.weight(1f)) {
                Text(option.patient.name, style = MaterialTheme.typography.bodyLarge, color = content)
                Text(
                    stringResource(Res.string.patient_meta, option.patient.document, option.patient.age),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (highlighted) content else colors.onSurfaceVariant,
                )
            }
            is SearchOption.AddNew -> {
                Icon(painterResource(Res.drawable.ic_person_add), null, Modifier.size(20.dp), tint = content)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(Res.string.search_add_named, option.name),
                    style = MaterialTheme.typography.bodyLarge,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (highlighted) KeyHint(stringResource(Res.string.search_enter))
    }
}
