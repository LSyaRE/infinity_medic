package com.luminesway.infinityclinic.consultations

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.PaginationBar
import com.luminesway.infinityclinic.ui.SectionHeader
import com.luminesway.infinityclinic.ui.rememberPagination
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Each issued prescription with the record that voided or replaced it (or null), newest first (R-12, R-43). */
internal fun prescriptionTimeline(all: List<Prescription>): List<Pair<Prescription, Prescription?>> =
    all.filter { it.status == PrescriptionStatus.EMITIDA }
        .sortedByDescending { it.issuedAt }
        .map { p -> p to all.firstOrNull { it.id == p.replacedById } }

private const val PageSize = 20

/**
 * The «Prescriptions» section of a patient's record: every prescription of the patient across consultations (R-43),
 * voided or replaced ones marked (R-12). Only the PDF is offered here (R-40); voiding and reissuing stay in the
 * consultation, which gives them their context.
 *
 * The server refuses the list to staff outside the health chain (R-21) and logs the READ, as the PDF's PRINT (R-22).
 *
 * @param onBack back to the patient overview.
 * @param onSessionExpired called when the server says the session ended.
 */
@Composable
fun PatientPrescriptionsScreen(
    token: String,
    clinicId: Long,
    document: String,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val api = remember { PrescriptionApi() }
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<Prescription>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(clinicId, document, reload) {
        failed = false
        when (val result = api.list(token, clinicId, document)) {
            is ApiResult.Ok -> all = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    val savePdf = rememberPdfSaver { saved -> if (saved) scope.launch { notify(Res.string.prescription_pdf_saved) } }
    val timeline = remember(all) { prescriptionTimeline(all.orEmpty()) }
    val pagination = rememberPagination(timeline, PageSize)

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(Res.string.option_prescriptions_title), onBack)
        // Read-only here: say where they are written instead of leaving the reader looking for a button. An empty list
        // says it in its own empty state, so the line would only repeat it.
        if (timeline.isNotEmpty()) {
            Text(
                stringResource(Res.string.prescriptions_issued_from_history), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        when {
            failed -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(Res.drawable.ic_cloud_off, Res.string.prescriptions_error_title, Res.string.consultations_error_body)
                Spacer(Modifier.height(20.dp))
                OutlinedButton(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
            }
            all == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            timeline.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(Res.drawable.ic_pharmacy, Res.string.prescriptions_empty_title, Res.string.prescriptions_empty_body)
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pagination.pageItems.forEach { (p, newer) ->
                    PrescriptionCard(
                        p, newer,
                        actions = listOf(
                            MenuAction(Res.string.prescription_download_pdf) {
                                scope.launch {
                                    when (val result = api.pdf(token, clinicId, document, p.id)) {
                                        is ApiResult.Ok -> savePdf(result.value, confidentialFileName("receta"), Res.string.pdf_doc_prescription)
                                        ApiResult.SessionExpired -> onSessionExpired()
                                        else -> notify(Res.string.prescription_pdf_failed)
                                    }
                                }
                            },
                        ),
                    )
                }
                if (timeline.size > PageSize) PaginationBar(pagination)
            }
        }
    }
}
