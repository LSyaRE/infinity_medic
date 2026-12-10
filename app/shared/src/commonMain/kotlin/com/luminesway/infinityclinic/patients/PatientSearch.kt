package com.luminesway.infinityclinic.patients

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import org.jetbrains.compose.resources.pluralStringResource
import com.luminesway.infinityclinic.ui.WindowSize
import com.luminesway.infinityclinic.ui.focusRing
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.foldForSearch
import com.luminesway.infinityclinic.shortcutHint
import com.luminesway.infinityclinic.ui.KeyHint
import com.luminesway.infinityclinic.ui.PatientRow
import com.luminesway.infinityclinic.ui.AddPatientOption
import com.luminesway.infinityclinic.ui.optionKeys
import com.luminesway.infinityclinic.ui.WithTooltip
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource


/**
 * True when every word of the query appears in the patient's [label][PatientSummary.displayLabel]
 * (accent/case-insensitive), so "ana torres" finds "Torres Pérez Ana María" (R-01), or the query is in the document.
 * R-08: a catastrophic patient is found by document only, so typing a name never ties it to the disease.
 */
internal fun PatientSummary.matches(query: String): Boolean {
    val q = foldForSearch(query.trim())
    val name = foldForSearch(displayLabel)
    return q.isEmpty() || q.split(Regex("\\s+")).all { it in name } || document.contains(q)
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
    // A 40dp slot so the header doesn't reflow while the control is away; P6: taller, not clipped, with large text.
    Box(modifier.heightIn(min = 40.dp)) {
        AnimatedVisibility(!open, enter = fadeIn(), exit = fadeOut()) {
            SearchTriggerField(onClick, morph(this, MaterialTheme.shapes.medium).fillMaxWidth().heightIn(min = 40.dp))
        }
    }
}

/** Narrow-screen variant: a search icon that morphs into the palette the same way. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.SearchIconTrigger(open: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(!open, enter = fadeIn(), exit = fadeOut()) {
            val label = stringResource(Res.string.search_open)
            WithTooltip(shortcutHint("K")?.let { "$label · $it" } ?: label) {
                IconButton(onClick = onClick, modifier = morph(this, CircleShape).focusRing()) {
                    Icon(painterResource(Res.drawable.ic_search), label)
                }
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
        border = BorderStroke(1.dp, colors.outline),
        modifier = modifier.focusRing(MaterialTheme.shapes.medium),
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
            shortcutHint("K")?.let { KeyHint(it) }
        }
    }
}

private sealed interface SearchOption {
    data class Patient(val patient: PatientSummary) : SearchOption
    data class AddNew(val name: String) : SearchOption
}

/**
 * Full-window search palette: dimmed backdrop, input on top, options below.
 * When nothing matches, "Add new patient" is offered as an option. Enter picks the highlighted option,
 * ↑/↓ move, Esc or a click on the backdrop closes.
 *
 * H14: it acts as a modal while open: focus can't leave the panel (Tab stays inside) and the caller hides everything
 * behind it from screen readers ([searchModalBackground]). It stays in the window's own tree instead of a Dialog or
 * Popup, which would be another window and break the morph from the header ([SearchTrigger]).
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
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
                    // A tap on the backdrop closes. A pointer handler, not a clickable: screen readers skip the scrim
                    // (Esc, back and the panel's own close button dismiss) instead of finding an unnamed button.
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            )
            val top = if (WindowSize.of(maxWidth) != WindowSize.COMPACT) 96.dp else 16.dp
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
    // P11: after ↑/↓ the status line announces the highlighted option; after typing, the number of results.
    var moved by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val paneLabel = stringResource(Res.string.search_open)
    val hint = stringResource(Res.string.patients_search_hint)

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
    val count = pluralStringResource(Res.plurals.search_status_count, matches.size, matches.size)
    val highlighted = when (val o = options.getOrNull(current)) {
        is SearchOption.Patient -> o.patient.displayLabel // R-08: the same label the row shows
        is SearchOption.AddNew -> stringResource(Res.string.search_add_named, o.name)
        null -> null
    }
    val status = if (moved && highlighted != null) stringResource(Res.string.search_status_option, highlighted, current + 1, options.size) else count

    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        modifier = sharedBounds
            // H14: focus stays in the panel while it is open, and it is announced as its own pane.
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
            .semantics { paneTitle = paneLabel }
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .shadow(24.dp, MaterialTheme.shapes.large, ambientColor = Color.Black, spotColor = Color.Black)
            // Swallow taps so they don't reach the backdrop. No clickable: it would merge the panel's texts (the
            // live status line, «no results») into one node and hide them from screen readers.
            .pointerInput(Unit) { detectTapGestures {} }
            .onPreviewKeyEvent { event ->
                (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) onDismiss() }
            }
            .optionKeys(options.size, current, onHighlight = { selected = it; moved = true }, onPick = { choose(options[it]) }),
    ) {
        Column {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(Res.drawable.ic_search), null, tint = colors.primary)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it; selected = 0; moved = false },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        // The visible hint goes away when typing: the field keeps it as its name.
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = hint },
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; selected = 0; moved = false }) {
                        Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.search_clear))
                    }
                } else {
                    // A real button (touch screens have no Esc key): 48dp, named for what it does.
                    val close = stringResource(Res.string.search_close)
                    WithTooltip(close) {
                        Box(
                            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button, onClickLabel = close, onClick = onDismiss)
                                .focusRing(MaterialTheme.shapes.small)
                                .clearAndSetSemantics { contentDescription = close; role = Role.Button; onClick(close) { onDismiss(); true } },
                            contentAlignment = Alignment.Center,
                        ) {
                            KeyHint(stringResource(Res.string.search_esc))
                        }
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
            // P11: a muted count; screen readers hear it politely as it changes, or the highlighted option after ↑/↓.
            Text(
                count,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
                    .clearAndSetSemantics { contentDescription = status; liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** H14: the highlighted option is announced as selected as ↑/↓ move it; Enter's hint sits at its end. */
@Composable
private fun OptionRow(option: SearchOption, highlighted: Boolean, onClick: () -> Unit) {
    val enter: @Composable RowScope.() -> Unit = { if (highlighted) KeyHint(stringResource(Res.string.search_enter)) }
    when (option) {
        is SearchOption.Patient -> PatientRow(
            option.patient, onClick,
            supporting = stringResource(Res.string.patient_meta, option.patient.document, option.patient.age),
            selected = highlighted, trailing = enter,
        )
        is SearchOption.AddNew -> AddPatientOption(option.name, onClick, selected = highlighted, trailing = enter)
    }
}

/**
 * H14: what goes on everything behind an open [SearchPalette]: hidden from screen readers, so the palette reads as
 * a modal. Focus is kept in the palette by the palette itself.
 */
fun Modifier.searchModalBackground(open: Boolean): Modifier = if (open) clearAndSetSemantics { } else this

