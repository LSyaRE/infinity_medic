package com.luminesway.infinityclinic.reports

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** The longest range a report covers, in days (both ends included): a year, leap or not. */
const val MAX_REPORT_DAYS = 366

enum class ReportError { RANGE_INVALID }

/**
 * The appointments of one day, by status. [scheduled] counts those still open (scheduled, confirmed or in progress).
 * The day is the branch's local day (R-44).
 */
@Serializable
data class DayCount(val date: LocalDate, val scheduled: Int = 0, val completed: Int = 0, val cancelled: Int = 0, val noShow: Int = 0) {
    val total: Int get() = scheduled + completed + cancelled + noShow
}

/** One professional's appointments in the range; [name] from their profile, null if they wrote none. */
@Serializable
data class ProfessionalCount(val email: String, val name: String? = null, val total: Int, val completed: Int, val noShow: Int) {
    val noShowRate: Double? get() = noShowRate(completed, noShow)
}

/**
 * F10: a clinic's counts from [from] to [to] (both included), for the dashboard and its CSV. R-21: only numbers and
 * professionals, never a patient's document, name or diagnosis. [branchId] is set when the report covers one branch
 * (a branch head's). [consultations] is null for staff outside the health chain. [days] has every day of the range,
 * empty ones too, so a chart doesn't skip any.
 */
@Serializable
data class ClinicReport(
    val from: LocalDate,
    val to: LocalDate,
    val branchId: Long? = null,
    val patientsRegistered: Int,
    val consultations: Int?,
    val days: List<DayCount>,
    val professionals: List<ProfessionalCount>,
) {
    val totalAppointments: Int get() = days.sumOf { it.total }
    val noShowRate: Double? get() = noShowRate(days.sumOf { it.completed }, days.sumOf { it.noShow })
}

/** The range must not run backwards nor pass [MAX_REPORT_DAYS] days. */
fun reportRangeErrors(from: LocalDate, to: LocalDate): Set<ReportError> =
    if (from.daysUntil(to) in 0 until MAX_REPORT_DAYS) emptySet() else setOf(ReportError.RANGE_INVALID)

/** Missed over finished (completed + missed); null when nothing finished, so the app shows «—» and not 0 %. */
fun noShowRate(completed: Int, noShow: Int): Double? =
    (completed + noShow).takeIf { it > 0 }?.let { noShow.toDouble() / it }

/**
 * The report as a CSV for Excel in Spanish: UTF-8 with a BOM (accents), `;` between fields, CRLF lines. The totals,
 * then a row per day, then a row per professional. Headers are Spanish and fixed: the CSV is a document, not UI.
 * Consultations are left out when [ClinicReport.consultations] is null (R-21).
 */
fun ClinicReport.toCsv(): String = buildString {
    fun row(vararg cells: Any?) = append(cells.joinToString(";") { cell(it?.toString() ?: "") }).append("\r\n")
    append('﻿')
    row("Reporte", from, to)
    row("Pacientes nuevos", patientsRegistered)
    consultations?.let { row("Consultas", it) }
    row("Citas", totalAppointments)
    row("Inasistencia", percent(noShowRate))
    append("\r\n")
    row("Día", "Pendientes", "Completadas", "Canceladas", "Inasistencias")
    days.forEach { row(it.date, it.scheduled, it.completed, it.cancelled, it.noShow) }
    append("\r\n")
    row("Profesional", "Citas", "Completadas", "Inasistencias", "Inasistencia")
    professionals.forEach { row(it.name ?: it.email, it.total, it.completed, it.noShow, percent(it.noShowRate)) }
}

private fun percent(rate: Double?): String = rate?.let { "${(it * 100).roundToInt()}%" } ?: "—"

/** Quotes a field holding `;`, quotes or line breaks, and defuses a leading formula character (CSV injection). */
private fun cell(value: String): String {
    val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@')) "'$value" else value
    return if (safe.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}
