package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.newUid
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.ui.AllergyStrip
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.WireJson
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import com.luminesway.infinityclinic.ui.DialogStep
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.ReviewStep
import com.luminesway.infinityclinic.ui.StepDialog
import com.luminesway.infinityclinic.ui.StepFlow
import com.luminesway.infinityclinic.ui.SuggestionList
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.medications.MedicationApi
import com.luminesway.infinityclinic.medications.matches
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The prescriptions (R-43) written in one consultation, below its card, shown while [expanded] (the card's documents
 * toggle). «Recetar» on the card sends [newRequests]: each increment opens the new-prescription form, with the
 * patient's [allergies] pinned on top (R-43). Anyone who sees clinical data sees them and
 * downloads their PDF; only [canPrescribe] staff (LOS art. 168) issue or reissue them. R-43: reissuing and voiding are
 * offered only on prescriptions [mayBeReplacedBy] the signed-in account (their author or the clinic's administrator).
 * R-12: nothing is edited; a voided or replaced prescription stays, marked. R-46: nothing here sends it to the patient.
 *
 * @param prescriptions every prescription of the patient; the section keeps those of [consultationIds].
 * @param consultationIds the versions of the consultation; new prescriptions hang from [currentId].
 * @param documentType the patient's; [DocumentType.SIN_DOCUMENTO] refuses a controlled prescription (R-02, R-43).
 * @param hasDiagnosis whether [currentId] has a CIE‑10 diagnosis, which a controlled prescription needs.
 * @param myEmail the signed-in account; with [isClinicAdmin], who may void or reissue ([mayBeReplacedBy]).
 * @param onChanged runs after one is issued or voided, to reload the list.
 * @param canIssue false while the profile lacks what issuing needs (R-42): reissuing is hidden (the card disables
 *   «Recetar»); voiding stays, since it issues nothing.
 */
@Composable
internal fun PrescriptionSection(
    token: String,
    clinicId: Long,
    document: String,
    documentType: DocumentType?,
    prescriptions: List<Prescription>,
    consultationIds: Set<Long>,
    currentId: Long,
    hasDiagnosis: Boolean,
    canPrescribe: Boolean,
    myEmail: String,
    isClinicAdmin: Boolean,
    snackbar: SnackbarHostState,
    onChanged: () -> Unit,
    onSessionExpired: () -> Unit,
    expanded: Boolean,
    newRequests: Int,
    allergies: String?,
    noKnownAllergies: Boolean,
    canIssue: Boolean = true,
) {
    val api = remember { PrescriptionApi() }
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<PrescriptionDraft?>(null) }
    var voiding by remember { mutableStateOf<Prescription?>(null) }
    var saving by remember { mutableStateOf(false) }
    // H10: why the open form's (or the void confirmation's) last save failed, shown inside it.
    var saveError by remember { mutableStateOf<String?>(null) }
    // H16: a new prescription keeps a local draft per consultation; a reissue doesn't.
    val newDraftKey = draftKey("prescription", myEmail, clinicId, document, currentId)
    // The clinic's catalog, loaded once when a form opens; offline or without access the field stays free text.
    var catalog by remember { mutableStateOf<List<Medication>>(emptyList()) }
    val formOpen = draft != null
    LaunchedEffect(formOpen, clinicId) {
        if (formOpen) (MedicationApi().list(token, clinicId) as? ApiResult.Ok)?.let { catalog = it.value }
    }
    val shown = prescriptions.filter { it.status == PrescriptionStatus.EMITIDA && it.consultationId in consultationIds }
    LaunchedEffect(newRequests) { if (newRequests > 0 && canPrescribe && canIssue) draft = PrescriptionDraft(currentId) }

    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    val savePdf = rememberPdfSaver { saved -> if (saved) scope.launch { notify(Res.string.prescription_pdf_saved) } }
    fun send(p: Prescription, done: StringResource) {
        saving = true
        saveError = null
        scope.launch {
            val result = api.create(token, clinicId, document, p)
            saving = false
            when (result) {
                is ApiResult.Ok -> {
                    if (p.status == PrescriptionStatus.EMITIDA && p.replacesId == null) localDrafts.clear(newDraftKey)
                    draft = null; voiding = null; onChanged(); notify(done)
                }
                ApiResult.Conflict -> { draft = null; voiding = null; onChanged(); notify(Res.string.prescription_already_replaced) }
                ApiResult.SessionExpired -> { draft = null; voiding = null; onSessionExpired() }
                ApiResult.Rejected -> saveError = getString(Res.string.save_rejected)
                ApiResult.Failed -> saveError = getString(Res.string.save_failed_offline)
            }
        }
    }

    if (expanded) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { p ->
            val newer = prescriptions.firstOrNull { it.id == p.replacedById }
            val replaceable = newer == null && p.mayBeReplacedBy(myEmail, isClinicAdmin)
            PrescriptionCard(
                p, newer,
                actions = listOfNotNull(
                    MenuAction(Res.string.prescription_download_pdf) {
                        scope.launch {
                            when (val result = api.pdf(token, clinicId, document, p.id)) {
                                is ApiResult.Ok -> savePdf(result.value, confidentialFileName("receta"), Res.string.pdf_doc_prescription)
                                ApiResult.SessionExpired -> onSessionExpired()
                                else -> notify(Res.string.prescription_pdf_failed)
                            }
                        }
                    },
                    if (canPrescribe && canIssue && replaceable) MenuAction(Res.string.prescription_replace) { draft = PrescriptionDraft.of(p, currentId) } else null,
                    if (replaceable) MenuAction(Res.string.prescription_void, destructive = true) { voiding = p } else null,
                ),
            )
        }
    }

    draft?.let { initial ->
        PrescriptionDialog(
            initial, documentType, hasDiagnosis, allergies, noKnownAllergies, saving, saveError, catalog,
            draftKey = newDraftKey.takeIf { initial.replaces == null },
            onDismiss = { draft = null; saveError = null }, onSave = { send(it, Res.string.prescription_issued) },
        )
    }
    voiding?.let { p ->
        val uid = remember(p) { newUid() } // A08: one per confirmation, so a retry doesn't void twice
        ConfirmDialog(
            title = stringResource(Res.string.prescription_void_title),
            body = stringResource(Res.string.prescription_void_body),
            confirmLabel = stringResource(Res.string.prescription_void),
            onDismiss = { voiding = null; saveError = null },
            onConfirm = { send(Prescription(p.consultationId, status = PrescriptionStatus.ANULADA, replacesId = p.id, uid = uid), Res.string.prescription_voided_done) },
            loading = saving,
            error = saveError,
        )
    }
}

/** One issued prescription; [newer] is the record that voided or replaced it, if any (R-12). */
@Composable
internal fun PrescriptionCard(p: Prescription, newer: Prescription?, actions: List<MenuAction>) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (newer == null) colors.surfaceContainerLowest else colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.prescription_meta, p.id, p.authorName ?: p.authorEmail, displayTime(p.issuedAt)), style = typography.bodySmall, color = colors.onSurfaceVariant)
                if (p.controlled) Text(stringResource(Res.string.prescription_controlled), style = typography.labelMedium, color = colors.tertiary)
                newer?.let {
                    Text(
                        if (it.status == PrescriptionStatus.ANULADA) stringResource(Res.string.prescription_voided, displayTime(it.issuedAt))
                        else stringResource(Res.string.prescription_replaced, displayTime(it.issuedAt), it.id),
                        style = typography.labelMedium, color = colors.error,
                    )
                }
                p.items.forEach { i -> Text(prescriptionLine(i), style = typography.bodyMedium) }
            }
            OverflowMenu(actions)
        }
    }
}

/**
 * The form's texts, kept as typed; [toPrescription] turns them into what is sent. R-43 (F3): [amount] is the quantity
 * in numbers (spelled out on the PDF), [quantity] its unit or presentation.
 */
@Serializable
internal data class ItemDraft(
    val generic: String = "", val brand: String = "", val concentration: String = "", val form: String = "",
    val route: String = "", val quantity: String = "", val dose: String = "", val frequency: String = "", val days: String = "",
    val amount: String = "", val antimicrobial: Boolean = false,
)

/**
 * Fills the item with the catalog entry [m]. R-43/R-12: the prescription keeps its own copy, so later edits to the
 * entry change nothing here. R-65: dose, frequency, days and amount are the patient's and stay as typed.
 */
internal fun ItemDraft.withMedication(m: Medication) = copy(
    generic = m.genericName, brand = m.brandName.orEmpty(), concentration = m.concentration, form = m.form,
    route = m.route, quantity = m.unit, antimicrobial = m.antimicrobial,
)

/** Up to [max] catalog entries matching [query] (none for a blank one), for the «Genérico» field's list. */
internal fun medicationSuggestions(catalog: List<Medication>, query: String, max: Int = 8): List<Medication> =
    if (query.isBlank()) emptyList() else catalog.filter { it.matches(query) }.take(max)

/**
 * A new prescription, or the reissue of [replaces] in consultation [consultationId]. [warningSigns] and
 * [recommendations] go on the tear-off indications for the patient (R-43). Serializable for its local draft (H16).
 */
@Serializable
internal data class PrescriptionDraft(
    val consultationId: Long,
    val controlled: Boolean = false,
    val items: List<ItemDraft> = listOf(ItemDraft()),
    val replaces: Long? = null,
    val warningSigns: String = "",
    val recommendations: String = "",
    /** A08: made once per draft, so saving it twice stores one prescription. */
    val uid: String = newUid(),
) {
    /** Cleaned; days that aren't a number become 0 and an amount that isn't one null, which [validate] rejects. */
    fun toPrescription() = Prescription(
        consultationId,
        items.map {
            PrescriptionItem(
                it.generic, it.brand, it.concentration, it.form, it.route, it.quantity, it.dose, it.frequency,
                it.days.trim().toIntOrNull() ?: 0, it.amount.trim().toIntOrNull(), it.antimicrobial,
            )
        },
        controlled, replacesId = replaces, warningSigns = warningSigns, recommendations = recommendations, uid = uid,
    ).cleaned()

    companion object {
        /** A reissue of [p]; one from before F3 has no amount, so its free-text quantity is to be retyped. */
        fun of(p: Prescription, consultationId: Long) = PrescriptionDraft(
            consultationId, p.controlled, replaces = p.id,
            items = p.items.map {
                ItemDraft(
                    it.genericName, it.brandName.orEmpty(), it.concentration, it.form, it.route, it.quantity, it.dose, it.frequency,
                    it.durationDays.toString(), it.quantityAmount?.toString().orEmpty(), it.antimicrobial,
                )
            },
            warningSigns = p.warningSigns.orEmpty(), recommendations = p.recommendations.orEmpty(),
        )
    }
}

private val PrescriptionError.message get() = when (this) {
    PrescriptionError.NO_ITEMS -> Res.string.prescription_error_no_items
    PrescriptionError.ITEM_INCOMPLETE -> Res.string.prescription_error_incomplete
    PrescriptionError.DURATION_INVALID -> Res.string.prescription_error_duration
    PrescriptionError.CONTROLLED_ONE_ITEM -> Res.string.prescription_error_one_item
    PrescriptionError.CONTROLLED_OVER_90_DAYS -> Res.string.prescription_error_90_days
    PrescriptionError.CONTROLLED_NO_DOCUMENT -> Res.string.prescription_error_no_document
    PrescriptionError.ORIGINAL_REQUIRED -> Res.string.save_rejected
    PrescriptionError.QUANTITY_AMOUNT_INVALID -> Res.string.prescription_error_amount
    PrescriptionError.NOTE_TOO_LONG -> Res.string.prescription_error_note_too_long
}

/** The prescription form's steps (R-43): the medicines, the tear-off indications, then the review (R-12). */
private enum class PrescriptionStep(override val title: StringResource, override val hint: StringResource) : DialogStep {
    MEDICINES(Res.string.prescription_step_medicines, Res.string.prescription_step_medicines_hint),
    INDICATIONS(Res.string.prescription_indications, Res.string.prescription_indications_hint),
    REVIEW(Res.string.review_step, Res.string.review_step_hint),
}

/**
 * Issue or reissue form, a [StepDialog] with [allergies] on top; [onSave] gets it cleaned and valid, [error] is why the
 * last try failed. Closing it with something typed asks to discard first. With a [draftKey] (new prescriptions only,
 * H16) what is typed is kept in [localDrafts] a second after the last change and a draft found on opening is offered
 * at the top of the first step; discarding the form drops it.
 */
@Composable
private fun PrescriptionDialog(
    initial: PrescriptionDraft,
    documentType: DocumentType?,
    hasDiagnosis: Boolean,
    allergies: String?,
    noKnownAllergies: Boolean,
    saving: Boolean,
    error: String?,
    catalog: List<Medication>,
    draftKey: String?,
    onDismiss: () -> Unit,
    onSave: (Prescription) -> Unit,
) {
    var d by remember { mutableStateOf(initial) }
    val flow = remember { StepFlow(PrescriptionStep.MEDICINES) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf(draftKey?.let { localDrafts[it] }) }
    LaunchedEffect(d) {
        if (draftKey == null || d == initial) return@LaunchedEffect
        delay(1_000)
        localDrafts.put(draftKey, WireJson.encodeToString(PrescriptionDraft.serializer(), d), Clock.System.now().toEpochMilliseconds())
    }
    val problems = d.toPrescription().validate(documentType)
    // A bad amount shows on its own field; a long note under the indications; the rest below the items.
    val itemErrors = (problems - PrescriptionError.QUANTITY_AMOUNT_INVALID - PrescriptionError.NOTE_TOO_LONG).map { it.message } +
        listOfNotNull(Res.string.prescription_error_diagnosis.takeIf { d.controlled && !hasDiagnosis })
    val invalid = setOfNotNull(
        PrescriptionStep.MEDICINES.takeIf { itemErrors.isNotEmpty() || PrescriptionError.QUANTITY_AMOUNT_INVALID in problems },
        PrescriptionStep.INDICATIONS.takeIf { PrescriptionError.NOTE_TOO_LONG in problems },
    )
    val showItemErrors = flow.showsErrors(PrescriptionStep.MEDICINES)
    fun setItem(index: Int, item: ItemDraft) { d = d.copy(items = d.items.toMutableList().also { it[index] = item }) }
    @Composable
    fun ErrorLines(errors: List<StringResource>) = errors.distinct().forEach {
        Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    StepDialog(
        title = stringResource(if (initial.replaces == null) Res.string.prescription_new else Res.string.prescription_replace_title),
        flow = flow,
        steps = PrescriptionStep.entries,
        invalid = invalid,
        saveLabel = stringResource(Res.string.prescription_issue),
        saving = saving,
        onCancel = { if (d != initial) confirmDiscard = true else onDismiss() },
        onSave = { onSave(d.toPrescription()) },
        error = error,
        review = true,
        header = { AllergyStrip(allergies, noKnownAllergies, Modifier.padding(bottom = 8.dp)) }, // R-43: in sight on every step
    ) {
        when (flow.step) {
            PrescriptionStep.MEDICINES -> {
                offered?.let { found ->
                    DraftNotice(
                        found.savedAt,
                        onRecover = {
                            // The draft's consultation is this one (the key says so); its uid comes back too (A08).
                            runCatching { WireJson.decodeFromString(PrescriptionDraft.serializer(), found.json) }.onSuccess { d = it }
                            offered = null
                        },
                        onDiscard = {
                            offered = null
                            draftKey?.let { localDrafts.clear(it) }
                        },
                        Modifier.padding(bottom = 12.dp),
                    )
                }
                if (initial.replaces != null) {
                    Text(stringResource(Res.string.prescription_replace_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CheckboxRow(d.controlled, { d = d.copy(controlled = it) }, stringResource(Res.string.prescription_controlled))
                if (d.controlled) {
                    Text(stringResource(Res.string.prescription_controlled_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BoxWithConstraints {
                    val wide = maxWidth >= TwoColumnDialog
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
                        d.items.forEachIndexed { index, item ->
                            ItemBlock(
                                index, item, wide, catalog, removable = d.items.size > 1,
                                amountInvalid = showItemErrors && item.amount.trim().toIntOrNull() !in 1..999,
                                onChange = { setItem(index, it) },
                                onRemove = { d = d.copy(items = d.items.filterIndexed { i, _ -> i != index }) },
                            )
                        }
                    }
                }
                if (!d.controlled) {
                    TextButton(onClick = { d = d.copy(items = d.items + ItemDraft()) }) { Text(stringResource(Res.string.prescription_add_item)) }
                }
                if (showItemErrors) ErrorLines(itemErrors)
            }
            PrescriptionStep.INDICATIONS -> {
                Field(d.warningSigns, { d = d.copy(warningSigns = it) }, Res.string.prescription_warning_signs, multiline = true)
                Field(d.recommendations, { d = d.copy(recommendations = it) }, Res.string.prescription_recommendations, multiline = true)
                if (flow.showsErrors(PrescriptionStep.INDICATIONS) && PrescriptionError.NOTE_TOO_LONG in problems) {
                    ErrorLines(listOf(PrescriptionError.NOTE_TOO_LONG.message))
                }
            }
            PrescriptionStep.REVIEW -> {
                val p = d.toPrescription()
                // R-12: the same note for a new one and a replacement; a replacement also repeats what happens to the original.
                if (initial.replaces != null) {
                    Text(stringResource(Res.string.prescription_replace_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                }
                ReviewStep(
                    stringResource(Res.string.review_note_prescription),
                    listOf(
                        Res.string.prescription_controlled to stringResource(Res.string.review_yes).takeIf { p.controlled },
                        Res.string.prescription_step_medicines to p.items.map { i -> prescriptionLine(i) }.joinToString("\n"),
                        Res.string.prescription_warning_signs to p.warningSigns,
                        Res.string.prescription_recommendations to p.recommendations,
                    ),
                )
            }
        }
    }
    if (confirmDiscard) {
        DiscardDialog(
            stringResource(Res.string.prescription_discard_title),
            onKeepEditing = { confirmDiscard = false },
            onDiscard = { draftKey?.let { localDrafts.clear(it) }; onDismiss() },
        )
    }
}

/** One medicine as the card and the review list it (LOS art. 7 g: the generic name first). */
@Composable
private fun prescriptionLine(i: PrescriptionItem) = stringResource(
    Res.string.prescription_item_line,
    listOfNotNull(i.genericName, i.brandName?.let { "($it)" }, i.concentration, i.form).joinToString(" "),
    i.dose, i.frequency, i.route, i.durationDays, i.quantityText(),
)

/**
 * One medicine's fields in an outlined block. When [wide], concentration · form and dose · frequency · duration share
 * a row; narrower, they stack.
 */
@Composable
private fun ItemBlock(
    index: Int,
    item: ItemDraft,
    wide: Boolean,
    catalog: List<Medication>,
    removable: Boolean,
    amountInvalid: Boolean,
    onChange: (ItemDraft) -> Unit,
    onRemove: () -> Unit,
) {
    @Composable
    fun Fields(vararg fields: @Composable () -> Unit) {
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { fields.forEach { Box(Modifier.weight(1f)) { it() } } }
        else fields.forEach { it() }
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(Res.string.prescription_item, index + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (removable) {
                    IconButton(onClick = onRemove) {
                        Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.prescription_remove_item))
                    }
                }
            }
            Column(Modifier.padding(end = 8.dp)) {
                // LOS art. 7 g: the generic name leads, and the catalog is searched by it (or the brand).
                val doseFocus = remember { FocusRequester() }
                var focused by remember { mutableStateOf(false) }
                var picked by remember { mutableStateOf<String?>(null) }
                val matches = medicationSuggestions(catalog, item.generic)
                // hasFocus on the wrapper: pressing a suggestion moves focus to it, and the list must stay.
                Column(Modifier.onFocusChanged { focused = it.hasFocus }) {
                    Field(item.generic, { onChange(item.copy(generic = it)) }, Res.string.prescription_generic)
                    if (focused && matches.isNotEmpty() && item.generic != picked) {
                        SuggestionList(matches, item.generic, "", onSelect = { m ->
                            picked = m.genericName
                            onChange(item.withMedication(m))
                            doseFocus.requestFocus()
                        }) { m ->
                            Text(
                                listOfNotNull(m.genericName, m.brandName?.let { "($it)" }, m.concentration, m.form).joinToString(" "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                Field(item.brand, { onChange(item.copy(brand = it)) }, Res.string.prescription_brand)
                Fields(
                    { Field(item.concentration, { onChange(item.copy(concentration = it)) }, Res.string.prescription_concentration) },
                    { Field(item.form, { onChange(item.copy(form = it)) }, Res.string.prescription_form) },
                )
                Field(item.route, { onChange(item.copy(route = it)) }, Res.string.prescription_route)
                Fields(
                    { Field(item.dose, { onChange(item.copy(dose = it)) }, Res.string.prescription_dose, modifier = Modifier.focusRequester(doseFocus)) },
                    { Field(item.frequency, { onChange(item.copy(frequency = it)) }, Res.string.prescription_frequency) },
                    { Field(item.days, { onChange(item.copy(days = it)) }, Res.string.prescription_days, keyboardType = KeyboardType.Number) },
                )
                // R-43: the quantity in numbers (spelled out on the PDF) next to its unit.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Field(
                            item.amount, { onChange(item.copy(amount = it)) }, Res.string.prescription_amount,
                            error = Res.string.prescription_error_amount.takeIf { amountInvalid },
                            keyboardType = KeyboardType.Number,
                        )
                    }
                    Box(Modifier.weight(2f)) { Field(item.quantity, { onChange(item.copy(quantity = it)) }, Res.string.prescription_unit) }
                }
                CheckboxRow(item.antimicrobial, { onChange(item.copy(antimicrobial = it)) }, stringResource(Res.string.prescription_antimicrobial))
            }
        }
    }
}
