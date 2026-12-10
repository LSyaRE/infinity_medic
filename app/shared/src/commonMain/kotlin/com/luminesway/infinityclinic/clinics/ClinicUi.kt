package com.luminesway.infinityclinic.clinics

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.ui.focusRing
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.InitialsAvatar
import com.luminesway.infinityclinic.ui.clickableRow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminesway.infinityclinic.resources.*
import io.github.vinceglb.filekit.ImageFormat
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.dialogs.compose.util.encodeToByteArray
import io.github.vinceglb.filekit.dialogs.compose.util.toImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import com.luminesway.infinityclinic.appShortcutHint
import com.luminesway.infinityclinic.ui.KeyHint
import org.jetbrains.compose.resources.stringResource
import com.luminesway.infinityclinic.patients.cleanName
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.patients.today
import kotlin.io.encoding.Base64
import kotlin.math.max
import kotlin.math.roundToInt

private const val LOGO_PX = 256

/**
 * Reads the picked image and shrinks it to at most 256 px per side as PNG, so phone photos upload fast and fit
 * the server's 1 MB limit. Null when the file isn't an image this platform can decode.
 */
internal suspend fun shrinkLogo(file: PlatformFile): ByteArray? = try {
    val source = file.toImageBitmap()
    val scale = minOf(1f, LOGO_PX.toFloat() / max(source.width, source.height))
    val w = max(1, (source.width * scale).roundToInt())
    val h = max(1, (source.height * scale).roundToInt())
    val target = ImageBitmap(w, h)
    Canvas(target).drawImageRect(
        source,
        srcOffset = IntOffset.Zero, srcSize = IntSize(source.width, source.height),
        dstOffset = IntOffset.Zero, dstSize = IntSize(w, h),
        paint = Paint().apply { filterQuality = FilterQuality.High },
    )
    target.encodeToByteArray(ImageFormat.PNG)
} catch (e: Exception) {
    if (e is CancellationException) throw e
    null
}

/**
 * The clinic's logo, or its initials on the brand color when it has none. Decorative: the name is always next to it.
 * Bound by height: a wide logo (most clinic logos) keeps its proportions up to [maxWidth] instead of being squeezed
 * into a square; square-ish logos get the rounded frame.
 */
@Composable
fun ClinicLogo(clinic: Clinic, size: Dp, modifier: Modifier = Modifier, maxWidth: Dp = size * 4) {
    val shape = RoundedCornerShape(size / 4)
    val bitmap = rememberLogo(clinic)
    val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: 1f
    when {
        bitmap != null && ratio >= WIDE_LOGO -> Image(
            bitmap, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = modifier.height(size).width(minOf(size * ratio, maxWidth)),
        )
        bitmap != null -> Image(
            bitmap, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = modifier.size(size).clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        )
        else -> InitialsAvatar(clinic.initials, size, modifier, containerColor = MaterialTheme.colorScheme.primary, shape = shape)
    }
}

@Composable
private fun rememberLogo(clinic: Clinic): ImageBitmap? =
    remember(clinic.logo) { clinic.logoBytes()?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } }

/** Width/height above which a logo is shown unframed at full width. */
private const val WIDE_LOGO = 1.25f

/**
 * The branch [this] account works in on this device, from the branch id stored for the clinic ([stored]); null means
 * every branch («Todas las sucursales»). Only the administrator works across branches and picks one, so a stored id
 * that no longer exists falls back to «Todas»; heads and workers are always in [Clinic.myBranchId]. A clinic with a
 * single branch is always in it: there is nothing to pick.
 */
fun Clinic.activeBranch(stored: Long?): Branch? =
    branches.singleOrNull() ?: branches.firstOrNull { it.id == if (isAdmin) stored else myBranchId }

/**
 * The header's identity and main control: the active clinic's logo and name, then «· branch» in a muted tone; a click
 * opens the list of clinics to switch in one step, plus "Nueva clínica" and "Administrar clínicas". Opens the same way
 * with a single clinic. The branch is cut first, then the clinic's name, before anything else in the header shrinks;
 * when cut, hovering shows it whole (desktop/web). [compact] (below 600dp, A6) names only where the person works: the
 * active branch, or the clinic without one, so «Centro Médico…» never eats the branch; the whole «Clínica · Sucursal»
 * is in the tooltip, the accessibility label and the menu's first line.
 *
 * @param branch the branch shown after the name: the active one, or null for every branch or none.
 * @param branchLabel what follows the name: [branch]'s name, «Todas las sucursales», or null for nothing.
 * @param onSelectBranch null for accounts tied to one branch; otherwise the menu lists the active clinic's branches
 *   and «Todas las sucursales» (null) under it, and this runs with the one picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClinicSwitcher(
    active: Clinic,
    clinics: List<Clinic>,
    onSelect: (Clinic) -> Unit,
    onNew: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    branch: Branch? = null,
    branchLabel: String? = branch?.name,
    onSelectBranch: ((Branch?) -> Unit)? = null,
    logoMaxWidth: Dp = 112.dp,
    compact: Boolean = false,
) {
    // On a phone a wide logo (usually the clinic's name as lettering) identifies it alone; the name would be cut
    // to a few letters next to it. With a branch it names the branch beside it. The full name stays in the tooltip,
    // the menu and the accessibility label.
    val logoOnly = compact && branch == null && rememberLogo(active)?.let { it.width.toFloat() / it.height >= WIDE_LOGO } == true
    var open by remember { mutableStateOf(false) }
    val fullName = listOfNotNull(active.name, branchLabel).joinToString(" · ")
    var truncated by remember(fullName) { mutableStateOf(false) }
    val label = stringResource(Res.string.clinic_switch_label, fullName)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { if (truncated || compact) PlainTooltip { Text(fullName) } },
            state = rememberTooltipState(),
            enableUserInput = truncated || compact,
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button, onClickLabel = label) { open = true }
                    .semantics(mergeDescendants = true) { contentDescription = label }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClinicLogo(active, 28.dp, maxWidth = logoMaxWidth)
                if (!logoOnly) {
                    Spacer(Modifier.width(10.dp))
                    // One text, so the ellipsis eats the branch first and the clinic's name only once it is gone.
                    Text(
                        if (compact) AnnotatedString(branch?.name ?: active.name) else buildAnnotatedString {
                            append(active.name)
                            if (branchLabel != null) withStyle(SpanStyle(color = muted)) { append(" · $branchLabel") }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { truncated = it.hasVisualOverflow },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    painterResource(Res.drawable.ic_expand_more), contentDescription = null,
                    tint = muted, modifier = Modifier.size(20.dp),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 280.dp, max = 360.dp)) {
            if (compact) {
                // The header names only the branch here: the menu starts with where the person works, whole.
                Text(
                    fullName, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                HorizontalDivider(Modifier.padding(bottom = 4.dp))
            }
            val check: @Composable () -> Unit = {
                Icon(painterResource(Res.drawable.ic_check), stringResource(Res.string.clinic_active), tint = MaterialTheme.colorScheme.primary)
            }
            clinics.forEachIndexed { index, clinic ->
                val isActive = clinic.id == active.id
                val hint = if (index < 9) appShortcutHint("${index + 1}") else null
                DropdownMenuItem(
                    text = { Text(clinic.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    // Fixed slot so names line up whatever the logo's shape.
                    leadingIcon = {
                        Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { ClinicLogo(clinic, 24.dp, maxWidth = 56.dp) }
                    },
                    trailingIcon = if (isActive) check else hint?.let { { KeyHint(it) } },
                    onClick = { open = false; if (!isActive) onSelect(clinic) },
                )
                // The active clinic's branches, for whoever works across them (the administrator).
                if (isActive && onSelectBranch != null) {
                    (listOf<Branch?>(null) + active.branches).forEach { b ->
                        DropdownMenuItem(
                            text = { Text(b?.name ?: stringResource(Res.string.branch_all), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
                                    Icon(painterResource(Res.drawable.ic_location), contentDescription = null, tint = muted, modifier = Modifier.size(20.dp))
                                }
                            },
                            trailingIcon = if (b?.id == branch?.id) check else null,
                            onClick = { open = false; if (b?.id != branch?.id) onSelectBranch(b) },
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.clinic_new)) },
                leadingIcon = { Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { Icon(painterResource(Res.drawable.ic_add), contentDescription = null) } },
                onClick = { open = false; onNew() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.clinic_manage)) },
                leadingIcon = { Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { Icon(painterResource(Res.drawable.ic_hospital), contentDescription = null) } },
                onClick = { open = false; onManage() },
            )
        }
    }
}

@Preview
@Composable
private fun ClinicSwitcherPreview() {
    val clinic = Clinic(1, "Centro Médico Norte", branches = listOf(Branch(1, "Matriz"), Branch(2, "Cumbayá")))
    MaterialTheme {
        ClinicSwitcher(clinic, listOf(clinic), {}, {}, {}, Modifier.width(320.dp), branch = clinic.branches[0], onSelectBranch = {})
    }
}

@Preview
@Composable
private fun ClinicSwitcherCompactPreview() {
    val clinic = Clinic(1, "Centro Médico Norte", branches = listOf(Branch(1, "Matriz"), Branch(2, "Cumbayá")))
    MaterialTheme {
        ClinicSwitcher(clinic, listOf(clinic), {}, {}, {}, Modifier.width(200.dp), branch = clinic.branches[1], compact = true)
    }
}

private val ClinicError.message: StringResource
    get() = when (this) {
        ClinicError.NAME_REQUIRED, ClinicError.BRANCH_NAME_REQUIRED, ClinicError.BRANCH_ADDRESS_REQUIRED,
        ClinicError.BRANCH_PROVINCE_REQUIRED -> Res.string.new_patient_required
        ClinicError.NAME_TOO_LONG, ClinicError.BRANCH_NAME_TOO_LONG,
        ClinicError.CONTACT_TOO_LONG, ClinicError.BRANCH_FIELD_TOO_LONG -> Res.string.clinic_name_too_long
        ClinicError.LOGO_TOO_BIG, ClinicError.LOGO_NOT_IMAGE -> Res.string.clinic_logo_invalid
        ClinicError.EMAIL_INVALID -> Res.string.new_patient_email_invalid
        ClinicError.TAX_ID_INVALID -> Res.string.clinic_tax_id_invalid
        ClinicError.BRANCH_DUPLICATE -> Res.string.clinic_branch_duplicate
        ClinicError.BRANCH_REQUIRED -> Res.string.clinic_branch_required
    }

/** Fields side by side from this width; stacked below it, so phone labels never get cut. */
internal val TWO_COLUMNS = 560.dp

/**
 * One text field of the clinic form. The supporting line is always reserved, so a message appearing doesn't push
 * the fields below, and fields in one row stay aligned whether or not one of them can fail.
 */
@Composable
internal fun ClinicField(
    value: String,
    onValueChange: (String) -> Unit,
    label: StringResource,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    readOnly: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = readOnly,
        label = { Text(stringResource(label)) },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = true,
        isError = error != null,
        supportingText = { Text(error.orEmpty()) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

/** Two fields in one row when there is room ([firstWeight] : 1), otherwise one under the other. */
@Composable
internal fun FieldPair(
    wide: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    firstWeight: Float = 1f,
) {
    if (wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.weight(firstWeight))
            second(Modifier.weight(1f))
        }
    } else {
        first(Modifier.fillMaxWidth())
        second(Modifier.fillMaxWidth())
    }
}

/** A titled group of the form: more room above the title than below, a hairline separating it from the last one. */
@Composable
internal fun FormSection(
    title: StringResource,
    hint: StringResource? = null,
    first: Boolean = false,
    content: @Composable () -> Unit, // laid out in the form's column
) {
    if (!first) HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    if (hint != null) {
        Spacer(Modifier.height(2.dp))
        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(16.dp))
    content()
}

/**
 * Identity, contact, branches and patient sharing, as titled sections. Used by the first-run screen and the
 * new/edit clinic page. Saved branches can be edited but not removed (their patients point at them); new ones can
 * be removed before saving. Errors show after the first save attempt, then update live.
 * [onSubmit] gets a validated, cleaned clinic; the caller saves it and keeps the form up until the server answers.
 * [onDirtyChange] reports whether anything differs from [initial], so the caller can guard leaving; each increment
 * of [saveRequests] (e.g. Ctrl/⌘+S) acts like pressing the save button. With [submitLabel] null the form draws no
 * save button: the page has it in its title row and sends [saveRequests].
 */
@Composable
fun ClinicForm(
    initial: Clinic,
    saving: Boolean,
    submitLabel: StringResource?,
    onSubmit: (Clinic) -> Unit,
    secondaryAction: @Composable RowScope.() -> Unit = {},
    onDirtyChange: (Boolean) -> Unit = {},
    saveRequests: Int = 0,
) {
    var name by remember { mutableStateOf(initial.name) }
    var logo by remember { mutableStateOf(initial.logo) }
    var share by remember { mutableStateOf(initial.sharePatients) }
    var staffType by remember { mutableStateOf(initial.myStaffType) }
    var taxId by remember { mutableStateOf(initial.taxId.orEmpty()) }
    var phone by remember { mutableStateOf(initial.phone.orEmpty()) }
    var email by remember { mutableStateOf(initial.email.orEmpty()) }
    // O2: a new clinic starts with one empty branch block, so the first branch isn't a hidden step.
    val startBranches = remember { initial.branches.ifEmpty { if (initial.id == 0L) listOf(Branch(name = "", uid = newUid())) else emptyList() } }
    var branches by remember { mutableStateOf(startBranches) }
    val newBranchFocus = remember { FocusRequester() }
    var focusNewBranch by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    // H11: permit dates with something half typed (by an id remembered beside each branch); saving waits for them.
    var badPermits by remember { mutableStateOf(emptySet<Any>()) }
    var unreadableImage by remember { mutableStateOf(false) }
    var readingImage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val draft = initial.copy(
        name = name, logo = logo, sharePatients = share, branches = branches, myStaffType = staffType,
        taxId = taxId, phone = phone, email = email,
    )
    // R-44: new branches must say their province here; saved ones from before it may stay without one.
    val errors = draft.validate(requireProvince = true)
    // Compared cleaned, so a stray space or an emptied optional field doesn't count as a change.
    val dirty = draft.cleaned() != initial.copy(branches = startBranches).cleaned()
    val canSave = !saving && !readingImage && (initial.id == 0L || dirty)
    LaunchedEffect(dirty) { onDirtyChange(dirty) }
    // Message for a field, only once the user has tried to save. [max] fills "Máximo %d caracteres".
    @Composable
    fun shown(found: ClinicError?, max: Int = MAX_CONTACT): String? =
        found?.takeIf { submitted }?.let { stringResource(it.message, max) }
    // One requester per place an error can be, so a failed save scrolls the first one into view.
    val identityView = remember { BringIntoViewRequester() }
    val contactView = remember { BringIntoViewRequester() }
    val branchesView = remember { BringIntoViewRequester() }
    val branchViews = remember(branches.size) { List(branches.size) { BringIntoViewRequester() } }
    val submit = {
        submitted = true
        if (errors.isEmpty() && badPermits.isEmpty() && canSave) onSubmit(draft.cleaned())
        else if (errors.isNotEmpty()) scope.launch {
            val keys = branches.map { cleanName(it.name).lowercase() }
            val firstBadBranch = branches.indices.firstOrNull { i ->
                branches[i].validate(requireProvince = true).isNotEmpty() || (keys[i].isNotEmpty() && keys.indexOf(keys[i]) != i)
            }
            when {
                errors.any { it == ClinicError.NAME_REQUIRED || it == ClinicError.NAME_TOO_LONG } -> identityView.bringIntoView()
                errors.any { it == ClinicError.EMAIL_INVALID || it == ClinicError.CONTACT_TOO_LONG || it == ClinicError.TAX_ID_INVALID } ->
                    contactView.bringIntoView()
                firstBadBranch != null -> branchViews.getOrNull(firstBadBranch)?.bringIntoView()
                ClinicError.BRANCH_REQUIRED in errors -> branchesView.bringIntoView()
            }
        }
    }
    // Only presses made while this form is open: the counter outlives each editor.
    val requestsAtOpen = remember { saveRequests }
    LaunchedEffect(saveRequests) { if (saveRequests > requestsAtOpen) submit() }

    val picker = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) scope.launch {
            readingImage = true
            val bytes = shrinkLogo(file)
            readingImage = false
            unreadableImage = bytes == null
            if (bytes != null) logo = Base64.encode(bytes)
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= TWO_COLUMNS
        Column(Modifier.fillMaxWidth()) {
            FormSection(Res.string.clinic_section_identity, Res.string.clinic_required_legend, first = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(contentAlignment = Alignment.Center) {
                        ClinicLogo(draft.copy(name = name.ifBlank { "?" }), 72.dp, maxWidth = 200.dp)
                        if (readingImage) CircularProgressIndicator(Modifier.size(32.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            OutlinedButton(onClick = { picker.launch() }, enabled = !readingImage) {
                                Text(stringResource(if (logo == null) Res.string.clinic_logo_pick else Res.string.clinic_logo_change))
                            }
                            if (logo != null) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { logo = null; unreadableImage = false }) {
                                    Text(stringResource(Res.string.clinic_logo_remove))
                                }
                            }
                        }
                        val logoProblem = unreadableImage || ClinicError.LOGO_NOT_IMAGE in errors || ClinicError.LOGO_TOO_BIG in errors
                        Text(
                            stringResource(if (logoProblem) Res.string.clinic_logo_invalid else Res.string.clinic_logo_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (logoProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                ClinicField(
                    name, { name = it }, Res.string.clinic_name, Modifier.fillMaxWidth().bringIntoViewRequester(identityView),
                    error = shown(errors.firstOrNull { it == ClinicError.NAME_REQUIRED || it == ClinicError.NAME_TOO_LONG }, MAX_CLINIC_NAME),
                )
            }

            FormSection(Res.string.clinic_section_contact, Res.string.clinic_section_contact_hint) {
                Spacer(Modifier.bringIntoViewRequester(contactView))
                val contactTooLong = ClinicError.CONTACT_TOO_LONG.takeIf { it in errors }
                FieldPair(
                    wide,
                    // Filtered as typed: the RUC takes 13 digits, phones only what a phone number can hold.
                    first = {
                        ClinicField(
                            taxId, { taxId = taxIdChars(it) }, Res.string.clinic_tax_id, it,
                            shown(ClinicError.TAX_ID_INVALID.takeIf { it in errors }), KeyboardType.Number,
                        )
                    },
                    second = {
                        ClinicField(
                            phone, { phone = phoneChars(it) }, Res.string.clinic_phone, it,
                            shown(contactTooLong.takeIf { phone.trim().length > MAX_CONTACT }), KeyboardType.Phone,
                        )
                    },
                )
                ClinicField(
                    email, { email = it }, Res.string.clinic_email, Modifier.fillMaxWidth(),
                    error = shown(ClinicError.EMAIL_INVALID.takeIf { it in errors }), keyboardType = KeyboardType.Email,
                )
            }

            FormSection(Res.string.clinic_branches, Res.string.clinic_branches_hint) {
                val keys = branches.map { cleanName(it.name).lowercase() }
                branches.forEachIndexed { index, branch ->
                    val own = branch.validate(requireProvince = true)
                    val duplicate = keys[index].isNotEmpty() && keys.indexOf(keys[index]) != index
                    val permitId = remember { Any() }
                    BranchEditor(
                        branch = branch,
                        showErrors = submitted,
                        onPermitValidity = { ok -> badPermits = if (ok) badPermits - permitId else badPermits + permitId },
                        wide = wide,
                        nameError = shown(
                            if (duplicate) ClinicError.BRANCH_DUPLICATE
                            else own.firstOrNull { it == ClinicError.BRANCH_NAME_REQUIRED || it == ClinicError.BRANCH_NAME_TOO_LONG },
                            MAX_CLINIC_NAME,
                        ),
                        addressError = shown(
                            if (branch.address.isBlank()) ClinicError.BRANCH_ADDRESS_REQUIRED
                            else ClinicError.BRANCH_FIELD_TOO_LONG.takeIf { branch.address.trim().length > MAX_ADDRESS },
                            MAX_ADDRESS,
                        ),
                        provinceError = shown(ClinicError.BRANCH_PROVINCE_REQUIRED.takeIf { it in own }),
                        // The only one of the folded fields that can fail: a RUES code past the length cap.
                        regulatoryError = shown(ClinicError.BRANCH_FIELD_TOO_LONG.takeIf { branch.ruesCode.orEmpty().trim().length > MAX_CONTACT }),
                        onChange = { edited -> branches = branches.mapIndexed { i, b -> if (i == index) edited else b } },
                        // O2: the last branch stays: a clinic needs one.
                        onRemove = if (branch.id == 0L && branches.size > 1) ({ branches = branches.filterIndexed { i, _ -> i != index } }) else null,
                        nameModifier = if (index == branches.lastIndex) Modifier.focusRequester(newBranchFocus) else Modifier,
                        modifier = branchViews.getOrNull(index)?.let { Modifier.bringIntoViewRequester(it) } ?: Modifier,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (submitted && ClinicError.BRANCH_REQUIRED in errors) {
                    Text(
                        stringResource(Res.string.clinic_branch_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 12.dp).bringIntoViewRequester(branchesView),
                    )
                }
                LaunchedEffect(branches.size) {
                    if (focusNewBranch) { focusNewBranch = false; runCatching { newBranchFocus.requestFocus() } }
                }
                OutlinedButton(
                    onClick = { branches = branches + Branch(name = "", uid = newUid()); focusNewBranch = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, // wide: pills are only for small controls
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(painterResource(Res.drawable.ic_add), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(Res.string.clinic_branch_add))
                }
                if (branches.any { it.id != 0L }) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(Res.string.clinic_branch_kept),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            FormSection(Res.string.clinic_section_patients) {
                // The whole row is the control: one target, and the switch is announced with its label.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 48.dp).focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
                        .toggleable(value = share, role = Role.Switch, onValueChange = { share = it })
                        .padding(vertical = 8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.clinic_share), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(Res.string.clinic_share_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Switch(checked = share, onCheckedChange = null)
                }
                // R-21: the administrator's own type, picked once when creating the clinic.
                if (initial.id == 0L) StaffTypeChips(staffType, { staffType = it }, Res.string.clinic_my_staff_type)
            }

            if (submitLabel != null) Row(Modifier.fillMaxWidth().padding(top = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                secondaryAction()
                Spacer(Modifier.weight(1f))
                if (dirty && initial.id != 0L) {
                    Text(
                        stringResource(Res.string.clinic_unsaved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
                LoadingButton(stringResource(submitLabel), loading = saving, onClick = submit, enabled = canSave)
            }
        }
    }
}

/**
 * One branch inside the form: an outlined block with name | phone, address, city | province, then the regulatory
 * fields (R-50) folded behind a «Datos regulatorios» row. The ✕ to remove it sits in the
 * name field and is there only for unsaved branches ([onRemove] null), which is also why there is no title row:
 * the name field already says which branch it is. A half-typed permit date reports itself through [onPermitValidity]
 * and, with [showErrors] (a save was tried), says so even while focused (H11).
 */
@Composable
private fun BranchEditor(
    branch: Branch,
    showErrors: Boolean,
    onPermitValidity: (Boolean) -> Unit,
    wide: Boolean,
    nameError: String?,
    addressError: String?,
    provinceError: String?,
    regulatoryError: String?,
    onChange: (Branch) -> Unit,
    onRemove: (() -> Unit)?,
    nameModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (listOfNotNull(nameError, addressError, provinceError, regulatoryError).isNotEmpty()) colors.error else colors.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
            FieldPair(
                wide,
                first = {
                    ClinicField(
                        branch.name, { onChange(branch.copy(name = it)) }, Res.string.clinic_branch_name, it.then(nameModifier), nameError,
                        trailingIcon = onRemove?.let { remove ->
                            {
                                IconButton(onClick = remove) {
                                    Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.clinic_branch_remove))
                                }
                            }
                        },
                    )
                },
                second = {
                    ClinicField(
                        branch.phone.orEmpty(), { onChange(branch.copy(phone = phoneChars(it))) }, Res.string.clinic_phone, it,
                        keyboardType = KeyboardType.Phone,
                    )
                },
                firstWeight = 1.4f,
            )
            // R-44: the province sets the documents' time zone, so it stays out of the folded part.
            ClinicField(
                branch.address, { onChange(branch.copy(address = it)) }, Res.string.clinic_branch_address, Modifier.fillMaxWidth(), addressError,
                leadingIcon = { Icon(painterResource(Res.drawable.ic_location), contentDescription = null, tint = colors.primary) },
            )
            FieldPair(
                wide,
                first = { ClinicField(branch.city.orEmpty(), { onChange(branch.copy(city = it)) }, Res.string.clinic_branch_city, it) },
                second = {
                    ChoiceField(
                        branch.province, Province.entries, { it.label }, { onChange(branch.copy(province = it)) },
                        Res.string.clinic_branch_province, it, provinceError,
                    )
                },
            )
            // R-50: typology, RUES and the ACESS permit are filled once a year at most, so they fold away. A field
            // with an error opens them; an expiring permit keeps its warning in sight on the folded row.
            val warning = permitWarning(branch)
            val forced = regulatoryError != null
            var open by remember { mutableStateOf(false) }
            val expanded = open || forced
            val foldState = stringResource(if (expanded) Res.string.state_expanded else Res.string.state_collapsed)
            // A disclosure: read as «Desplegado/Plegado» with expand/collapse actions, not as an on/off switch.
            Row(
                Modifier.fillMaxWidth().clickableRow({ open = !open }, shape = MaterialTheme.shapes.small, enabled = !forced)
                    .semantics {
                        stateDescription = foldState
                        if (!forced) { if (expanded) collapse { open = false; true } else expand { open = true; true } }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(if (expanded) Res.drawable.ic_expand_more else Res.drawable.ic_chevron_right), contentDescription = null,
                    tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.clinic_regulatory), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        warning ?: stringResource(Res.string.clinic_regulatory_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (warning != null) colors.error else colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                // R-50: the branch's typology (AM 00030-2020), picked from the norm's list.
                ChoiceField(
                    branch.typology, Typology.entries, { typologyText(it) }, { onChange(branch.copy(typology = it)) },
                    Res.string.clinic_branch_typology, Modifier.fillMaxWidth(),
                )
                FieldPair(
                    wide,
                    first = {
                        ClinicField(
                            branch.ruesCode.orEmpty(), { onChange(branch.copy(ruesCode = it.take(MAX_CONTACT))) }, Res.string.clinic_branch_rues, it,
                            regulatoryError,
                        )
                    },
                    // R-50: when the yearly ACESS permit expires; near or past that day the field says so in the error color.
                    second = {
                        DateField(
                            branch.permitExpiresOn, { onChange(branch.copy(permitExpiresOn = it)) }, stringResource(Res.string.clinic_branch_permit), it,
                            error = warning, showErrors = showErrors, onValidityChange = onPermitValidity,
                        )
                    },
                )
            }
        }
    }
}

/** Display name of an establishment typology (R-50): "Consultorio general". */
internal val Typology.label: StringResource
    get() = when (this) {
        Typology.HEALTH_POST -> Res.string.typology_HEALTH_POST
        Typology.GENERAL_PRACTICE -> Res.string.typology_GENERAL_PRACTICE
        Typology.HEALTH_CENTER_A -> Res.string.typology_HEALTH_CENTER_A
        Typology.HEALTH_CENTER_B -> Res.string.typology_HEALTH_CENTER_B
        Typology.HEALTH_CENTER_C -> Res.string.typology_HEALTH_CENTER_C
        Typology.PRISON_HEALTH_CENTER -> Res.string.typology_PRISON_HEALTH_CENTER
        Typology.SPECIALTY_PRACTICE -> Res.string.typology_SPECIALTY_PRACTICE
        Typology.SPECIALTY_CENTER -> Res.string.typology_SPECIALTY_CENTER
        Typology.DAY_HOSPITAL -> Res.string.typology_DAY_HOSPITAL
        Typology.MENTAL_HEALTH_CENTER -> Res.string.typology_MENTAL_HEALTH_CENTER
        Typology.BASIC_HOSPITAL -> Res.string.typology_BASIC_HOSPITAL
        Typology.GENERAL_HOSPITAL -> Res.string.typology_GENERAL_HOSPITAL
        Typology.SPECIALIZED_CENTER -> Res.string.typology_SPECIALIZED_CENTER
        Typology.SPECIALIZED_HOSPITAL -> Res.string.typology_SPECIALIZED_HOSPITAL
        Typology.SPECIALTIES_HOSPITAL -> Res.string.typology_SPECIALTIES_HOSPITAL
    }

@Composable
private fun typologyText(typology: Typology): String = "${stringResource(typology.label)} (${typology.code})"

/** R-50: "El permiso ACESS vence/venció el …" when [Branch.permitNeedsRenewal], otherwise null. */
@Composable
internal fun permitWarning(branch: Branch): String? {
    val today = remember { today() }
    val date = branch.permitExpiresOn?.takeIf { branch.permitNeedsRenewal(today) } ?: return null
    return stringResource(if (date < today) Res.string.clinic_branch_permit_expired else Res.string.clinic_branch_permit_expiring, date.display())
}

/** "Clínicas" section: every clinic with its contact data and branches, which one is active, and how to switch or edit. */
@Composable
fun ClinicsList(clinics: List<Clinic>, activeId: Long, onUse: (Clinic) -> Unit, onEdit: (Clinic) -> Unit, onDelete: (Clinic) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        val wide = maxWidth >= 600.dp
        // Room for wide logos only when some clinic has a logo; initials alone don't need a 96dp gap.
        val logoSlot = when {
            clinics.none { it.logoHash != null } -> 40.dp
            wide -> 96.dp
            else -> 56.dp
        }
        Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column {
                clinics.forEachIndexed { index, clinic ->
                    if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                    ClinicRow(
                        clinic, isActive = clinic.id == activeId, logoSlot,
                        onUse = { onUse(clinic) }, onEdit = { onEdit(clinic) }, onDelete = { onDelete(clinic) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ClinicRow(
    clinic: Clinic, isActive: Boolean, logoSlot: Dp, onUse: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Its options behind ⋮, not a row of buttons: only what this account may do here.
    val actions = buildList {
        if (!isActive) add(MenuAction(Res.string.clinic_use, onClick = onUse))
        if (clinic.isAdmin) {
            add(MenuAction(Res.string.action_edit, onClick = onEdit))
            add(MenuAction(Res.string.action_delete, destructive = true, onClick = onDelete))
        }
    }
    // The whole row opens the editor, like a patient row opens the patient; the buttons stay as the explicit way.
    // Only the administrator edits: for heads and workers the row is information, with "Usar esta clínica".
    val editLabel = stringResource(Res.string.action_edit)
    Column(
        Modifier.fillMaxWidth()
            .then(if (clinic.isAdmin) Modifier.clickableRow(onEdit, onClickLabel = editLabel) else Modifier)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // Fixed slot, so names line up whether the logo is wide, square or initials.
            Box(Modifier.width(logoSlot).heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                ClinicLogo(clinic, 40.dp, maxWidth = logoSlot)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        clinic.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isActive) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(Res.string.clinic_active),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onPrimaryContainer,
                            modifier = Modifier.background(colors.primaryContainer, MaterialTheme.shapes.small)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                val contact = listOfNotNull(
                    clinic.taxId?.let { stringResource(Res.string.clinic_tax_id_value, it) }, clinic.phone, clinic.email,
                ) + stringResource(if (clinic.sharePatients) Res.string.clinic_shares else Res.string.clinic_private)
                // Someone else's clinic: say what the account is there, and where.
                val place = clinic.branches.firstOrNull { it.id == clinic.myBranchId }?.name
                if (!clinic.isAdmin && place != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(Res.string.role_in_branch, stringResource(clinic.role.label), place),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(contact.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            OverflowMenu(actions, Modifier.offset(x = 8.dp, y = (-4).dp))
        }
        // Branches sit under the name, on the same axis, one line each: name, then where it is.
        Column(Modifier.padding(start = logoSlot + 16.dp, top = 12.dp)) {
            if (clinic.branches.isEmpty()) {
                Text(stringResource(Res.string.clinic_branches_empty), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            clinic.branches.forEach { branch ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        painterResource(Res.drawable.ic_location), contentDescription = null, tint = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp).size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(branch.name, style = MaterialTheme.typography.bodyMedium)
                        val where = listOfNotNull(branch.address.ifBlank { null }, branch.city, branch.phone).joinToString(" · ")
                        // Branches made before addresses existed: say so here, the edit page asks for it.
                        if (branch.address.isBlank()) {
                            Text(stringResource(Res.string.clinic_branch_no_address), style = MaterialTheme.typography.bodySmall, color = colors.error)
                        } else {
                            Text(where, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        // R-50: the administrator renews the ACESS permit, so only they see it's due.
                        if (clinic.isAdmin) permitWarning(branch)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error)
                        }
                    }
                }
            }
        }
    }
}

/**
 * New (id 0) or edit clinic as a page of the Clínicas section, not a modal: the form is long and deserves the room,
 * and nothing is lost to a stray click. Its save sits in the page's title row and arrives as [saveRequests]; the way
 * back is the title row's ‹. [footer] goes under the form (the danger zone).
 */
@Composable
fun ClinicEditor(
    initial: Clinic,
    saving: Boolean,
    onSave: (Clinic) -> Unit,
    onDirtyChange: (Boolean) -> Unit,
    saveRequests: Int,
    footer: @Composable () -> Unit = {},
) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 24.dp, bottom = 96.dp)) {
            Column(Modifier.widthIn(max = 720.dp)) {
                ClinicForm(
                    initial, saving, submitLabel = null, onSubmit = onSave,
                    onDirtyChange = onDirtyChange,
                    saveRequests = saveRequests,
                )
                footer()
            }
        }
        // A hairline under the title once the form scrolls beneath it, instead of a hard cut; as wide as the form.
        if (scroll.value > 0) HorizontalDivider(Modifier.widthIn(max = 720.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}
