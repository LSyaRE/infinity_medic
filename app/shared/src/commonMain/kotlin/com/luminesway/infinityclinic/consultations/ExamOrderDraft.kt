package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.newUid

/**
 * The new exam order form as typed: [itemsText] holds one exam per line (D-F9-2: free text until there is an official
 * catalogue), [consultationId] the consultation it is written in (D-F9-3: the newest by default), and
 * [diagnosisCode] which of that consultation's diagnoses to print; the server copies it (R-13).
 */
data class ExamOrderDraft(
    val consultationId: Long,
    val kind: ExamKind = ExamKind.LAB,
    val itemsText: String = "",
    val indication: String = "",
    val diagnosisCode: String? = null,
    /** A08: made once per draft, so saving it twice stores one order. */
    val uid: String = newUid(),
)

/** What is sent: one exam per line, cleaned. */
fun ExamOrderDraft.toOrder(): ExamOrder = ExamOrder(
    consultationId, kind, itemsText.lines(), indication,
    diagnosis = diagnosisCode?.let { Diagnosis(it, "", DiagnosisKind.DEFINITIVO) }, uid = uid,
).cleaned()

/** The same check the server makes ([validate]). */
fun ExamOrderDraft.errors(): Set<ExamOrderError> = toOrder().validate()
