package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.LabeledValue
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.onSubmitShortcut
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.ReviewStep
import com.luminesway.infinityclinic.ui.SectionHeader
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** How an order reads in the list: waiting for its result, with it, or annulled (R-12: an annulment is its own row). */
private enum class ExamGroup(val title: StringResource) {
    PENDING(Res.string.exam_group_pending), DONE(Res.string.exam_group_done), ANNULLED(Res.string.exam_group_annulled)
}

private val ExamOrder.group get() = when {
    replacedById != null -> ExamGroup.ANNULLED
    resultAt != null -> ExamGroup.DONE
    else -> ExamGroup.PENDING
}

private val ExamKind.label get() = if (this == ExamKind.LAB) Res.string.exam_kind_lab else Res.string.exam_kind_imaging

private val ExamOrderError.message get() = when (this) {
    ExamOrderError.NO_ITEMS -> Res.string.exam_error_no_items
    ExamOrderError.TOO_MANY_ITEMS -> Res.string.exam_error_too_many
    ExamOrderError.ITEM_TOO_LONG -> Res.string.exam_error_item_long
    ExamOrderError.INDICATION_REQUIRED -> Res.string.exam_error_indication
    ExamOrderError.INDICATION_TOO_LONG -> Res.string.exam_error_indication_long
    ExamOrderError.ORIGINAL_REQUIRED -> Res.string.save_rejected
    ExamOrderError.RESULT_INVALID, ExamOrderError.RESULT_TOO_BIG -> Res.string.exam_result_invalid
}

/**
 * The «Exams» section of a patient's record (F9): lab and imaging orders (forms 010 / 012) grouped as pending result,
 * with result and annulled, newest first.
 *
 * Anyone in the health chain sees them, prints them (R-40) and attaches or opens the scanned result, once (R-12).
 * «New order» and «Annul» only for [ordersExams] staff (D-F9-1); annulling only their own orders unless
 * administrator ([mayBeAnnulledBy]). An order is written on one of the patient's consultations, the newest by default
 * (D-F9-3), so without consultations a line says why there is nothing to write it on. The server logs every step (R-22).
 * «Nueva orden» is the page's main action, drawn by the caller.
 *
 * @param onBack back to the patient overview.
 * @param onSessionExpired called when the server says the session ended.
 * @param newRequested «Nueva orden» was asked (the page action, or «Exámenes» on a consultation): once the list has
 *   loaded the form opens on consultation [newOn] (the newest when null), then [onNewHandled] runs.
 */
@Composable
fun ExamOrdersScreen(
    token: String,
    clinic: Clinic,
    document: String,
    myEmail: String,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
    newRequested: Boolean = false,
    newOn: Long? = null,
    onNewHandled: () -> Unit = {},
) {
    val clinicId = clinic.id
    val canOrder = clinic.myStaffType.ordersExams
    val api = remember { ExamOrderApi() }
    val consultationApi = remember { ConsultationApi() }
    val scope = rememberCoroutineScope()
    var orders by remember { mutableStateOf<List<ExamOrder>?>(null) }
    var consultations by remember { mutableStateOf(emptyList<Consultation>()) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf<ExamOrderDraft?>(null) }
    var annulling by remember { mutableStateOf<ExamOrder?>(null) }
    var attaching by remember { mutableStateOf<ExamOrder?>(null) }
    var saving by remember { mutableStateOf(false) }
    // H10: why the open form's (or the annulment's) last save failed, shown inside it.
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(clinicId, document, reload) {
        failed = false
        when (val result = api.list(token, clinicId, document)) {
            is ApiResult.Ok -> {
                // D-F9-3: the current version of each consultation, newest first, to write the order on. Before the
                // orders, so a requested new order (which waits for them) finds its consultation.
                (consultationApi.list(token, clinicId, document) as? ApiResult.Ok)?.let { c ->
                    consultations = versionChains(c.value).map { it.first() }.sortedByDescending { it.attendedAt ?: it.createdAt }
                }
                orders = result.value
            }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    LaunchedEffect(newRequested, orders) {
        if (!newRequested || orders == null) return@LaunchedEffect
        if (canOrder) {
            val on = consultations.firstOrNull { it.id == newOn } ?: consultations.firstOrNull()
            if (on != null) draft = ExamOrderDraft(on.id) else scope.launch { notify(Res.string.exam_no_consultation) }
        }
        onNewHandled()
    }
    val onSaved: (Boolean) -> Unit = { saved -> if (saved) scope.launch { notify(Res.string.exam_file_saved) } }
    val savePdf = rememberPdfSaver(onSaved)
    val saveFile = rememberFileSaver(onSaved)
    fun download(id: Long, result: Boolean) = scope.launch {
        // R-40: a random name, never the patient's.
        when (val r = if (result) api.result(token, clinicId, document, id) else api.pdf(token, clinicId, document, id)) {
            is ApiResult.Ok ->
                if (result) saveFile(r.value, confidentialFileName("resultado", extensionOf(r.value)))
                else savePdf(r.value, confidentialFileName("examenes"), Res.string.pdf_doc_exam)
            ApiResult.SessionExpired -> onSessionExpired()
            else -> notify(Res.string.exam_file_failed)
        }
    }
    fun send(o: ExamOrder, done: StringResource) {
        saving = true
        saveError = null
        scope.launch {
            val result = api.create(token, clinicId, document, o)
            saving = false
            when (result) {
                is ApiResult.Ok -> { draft = null; annulling = null; reload++; notify(done) }
                ApiResult.Conflict -> { annulling = null; reload++; notify(Res.string.exam_already_annulled) }
                ApiResult.SessionExpired -> { draft = null; annulling = null; onSessionExpired() }
                ApiResult.Rejected -> saveError = getString(Res.string.save_rejected)
                ApiResult.Failed -> saveError = getString(Res.string.save_failed_offline)
            }
        }
    }
    val picker = rememberFilePickerLauncher(type = FileKitType.File(listOf("pdf", "png", "jpg", "jpeg"))) { file ->
        val target = attaching ?: return@rememberFilePickerLauncher
        attaching = null
        if (file != null) scope.launch {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (examResultErrors(bytes).isNotEmpty() || bytes == null) return@launch notify(Res.string.exam_result_invalid)
            when (api.attach(token, clinicId, document, target.id, ExamResult(Base64.encode(bytes)))) {
                is ApiResult.Ok, ApiResult.Conflict -> { reload++; notify(Res.string.exam_attached) }
                ApiResult.SessionExpired -> onSessionExpired()
                else -> notify(Res.string.exam_attach_failed)
            }
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(Res.string.option_exams_title), onBack)
        if (canOrder && orders != null && consultations.isEmpty()) {
            Text(
                stringResource(Res.string.exam_no_consultation), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        val list = orders
        when {
            failed -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RetryEmptyState(Res.string.exam_error_title, Res.string.consultations_error_body, onRetry = { reload++ })
            }
            list == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.none { it.status == ExamOrderStatus.SOLICITADA } -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(Res.drawable.ic_science, Res.string.exam_empty_title, if (canOrder) Res.string.exam_empty_body else Res.string.exam_empty_body_readonly)
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val byGroup = list.filter { it.status == ExamOrderStatus.SOLICITADA }.sortedByDescending { it.createdAt }.groupBy { it.group }
                ExamGroup.entries.forEach { group ->
                    val shown = byGroup[group] ?: return@forEach
                    Text(stringResource(group.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    shown.forEach { o ->
                        val annulment = list.firstOrNull { it.id == o.replacedById }
                        ExamOrderCard(
                            o, annulment,
                            actions = listOfNotNull(
                                MenuAction(Res.string.exam_pdf) { download(o.id, result = false) },
                                if (o.resultAt != null) MenuAction(Res.string.exam_view_result) { download(o.id, result = true) }
                                else if (annulment == null) MenuAction(Res.string.exam_attach) { attaching = o; picker.launch() }
                                else null,
                                if (canOrder && annulment == null && o.mayBeAnnulledBy(myEmail, clinic.isAdmin)) {
                                    MenuAction(Res.string.exam_annul, destructive = true) { annulling = o }
                                } else null,
                            ),
                        )
                    }
                }
            }
        }
    }

    draft?.let { initial ->
        ExamOrderDialog(initial, consultations, saving, saveError, onDismiss = { draft = null; saveError = null }, onSave = { send(it, Res.string.exam_saved) })
    }
    annulling?.let { o ->
        val uid = remember(o) { newUid() } // A08: one per confirmation, so a retry doesn't annul twice
        ConfirmDialog(
            title = stringResource(Res.string.exam_annul_title),
            body = stringResource(Res.string.exam_annul_body),
            confirmLabel = stringResource(Res.string.exam_annul),
            onDismiss = { annulling = null; saveError = null },
            onConfirm = { send(ExamOrder(o.consultationId, status = ExamOrderStatus.ANULADA, replacesId = o.id, uid = uid), Res.string.exam_annulled_done) },
            loading = saving,
            error = saveError,
        )
    }
}

/** One order: kind, who and when (R-11), the exams, the indication and diagnosis, and its result or annulment. */
@Composable
private fun ExamOrderCard(o: ExamOrder, annulment: ExamOrder?, actions: List<MenuAction>) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (annulment == null) colors.surfaceContainerLowest else colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(o.kind.label), style = typography.titleSmall)
                Text(stringResource(Res.string.exam_meta, o.id, o.authorName ?: o.authorEmail, displayTime(o.createdAt)), style = typography.bodySmall, color = colors.onSurfaceVariant)
                annulment?.let { Text(stringResource(Res.string.exam_annulled_meta, displayTime(it.createdAt)), style = typography.labelMedium, color = colors.onSurfaceVariant) }
                o.items.forEach { Text("• $it", style = typography.bodyMedium) }
                LabeledValue(Res.string.exam_indication, o.indication)
                LabeledValue(Res.string.exam_diagnosis, o.diagnosis?.let { "${it.code} ${it.description}" })
                o.resultAt?.let {
                    Text(stringResource(Res.string.exam_result_meta, o.resultBy.orEmpty(), displayTime(it)), style = typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            OverflowMenu(actions)
        }
    }
}

/**
 * New order form; [onSave] gets it cleaned and valid. Errors show after the first try; [error] is why the last save
 * failed. Closing it with something changed asks to discard first; while [saving] nothing else can be pressed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamOrderDialog(
    initial: ExamOrderDraft,
    consultations: List<Consultation>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (ExamOrder) -> Unit,
) {
    var d by remember { mutableStateOf(initial) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val cancel: () -> Unit = { if (!saving) { if (d != initial) confirmDiscard = true else onDismiss() } }
    var attempted by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    val errors = d.errors()
    val consultation = consultations.firstOrNull { it.id == d.consultationId }
    fun errorOf(vararg kinds: ExamOrderError) = kinds.firstOrNull { attempted && it in errors }?.message

    val diagnoses = consultation?.diagnoses.orEmpty()
    val diagnosis = diagnoses.firstOrNull { it.code == d.diagnosisCode } ?: diagnoses.firstOrNull()

    // R-12: the form, then a review of what will be ordered; Esc and Cancelar close it, a click outside doesn't.
    val save = { if (errors.isEmpty()) onSave(d.toOrder()) }
    val review = { attempted = true; reviewing = errors.isEmpty() }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, // the StepDialog's surface: one look for every form
        // A7: Ctrl/⌘+Enter is the filled button: Revisar, then Ordenar.
        modifier = Modifier.onSubmitShortcut { if (!reviewing) review() else if (!saving) save() },
        onDismissRequest = cancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { DialogTitle(stringResource(Res.string.exam_new)) },
        text = { Column {
            if (reviewing) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                val order = d.toOrder()
                ReviewStep(
                    stringResource(Res.string.review_note_exam),
                    listOf(
                        Res.string.exam_kind to stringResource(d.kind.label),
                        Res.string.exam_consultation to consultation?.let { "${it.reason} · ${displayTime(it.attendedAt ?: it.createdAt)}" },
                        Res.string.exam_diagnosis to diagnosis?.let { "${it.code} ${it.description}" },
                        Res.string.exam_items to order.items.joinToString("\n"),
                        Res.string.exam_indication to order.indication,
                    ),
                )
            } else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    ExamKind.entries.forEachIndexed { index, kind ->
                        SegmentedButton(
                            selected = d.kind == kind, onClick = { d = d.copy(kind = kind) },
                            shape = SegmentedButtonDefaults.itemShape(index, ExamKind.entries.size),
                        ) { Text(stringResource(kind.label)) }
                    }
                }
                ChoiceField(
                    consultation, consultations, { "${it.reason} · ${displayTime(it.attendedAt ?: it.createdAt)}" },
                    { d = d.copy(consultationId = it.id, diagnosisCode = null) }, Res.string.exam_consultation,
                )
                if (diagnoses.size > 1) {
                    ChoiceField(
                        diagnosis, diagnoses, { "${it.code} ${it.description}" },
                        { d = d.copy(diagnosisCode = it.code) }, Res.string.exam_diagnosis,
                    )
                } else {
                    LabeledValue(Res.string.exam_diagnosis, diagnosis?.let { "${it.code} ${it.description}" }, Modifier.padding(bottom = 8.dp))
                }
                Field(
                    d.itemsText, { d = d.copy(itemsText = it) }, Res.string.exam_items, multiline = true,
                    error = errorOf(ExamOrderError.NO_ITEMS, ExamOrderError.TOO_MANY_ITEMS, ExamOrderError.ITEM_TOO_LONG),
                )
                Field(
                    d.indication, { d = d.copy(indication = it) }, Res.string.exam_indication, multiline = true,
                    error = errorOf(ExamOrderError.INDICATION_REQUIRED, ExamOrderError.INDICATION_TOO_LONG),
                )
            }
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                DialogError(error)
            }
        } },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reviewing) {
                    OutlinedButton(onClick = { reviewing = false }, enabled = !saving) { Text(stringResource(Res.string.action_back)) }
                    LoadingButton(stringResource(Res.string.exam_order), loading = saving, onClick = save)
                } else {
                    Button(onClick = review) { Text(stringResource(Res.string.review_action)) }
                }
            }
        },
        dismissButton = { TextButton(onClick = cancel, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(stringResource(Res.string.exam_discard_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
    }
}
