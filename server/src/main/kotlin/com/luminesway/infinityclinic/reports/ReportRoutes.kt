package com.luminesway.infinityclinic.reports

import com.luminesway.infinityclinic.Appointments
import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Consultations
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.agenda.AppointmentStatus
import com.luminesway.infinityclinic.agenda.stored
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.pdf.branchZone
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Instant
import java.time.ZoneOffset

/**
 * F10: a clinic's counts for the dashboard and its CSV. R-21: it reads documents only to count rows and answers
 * numbers and professionals, never a patient. A branch head gets their branch only; consultations only reach the
 * health chain. Each row counts on the local day of its branch (R-44, [branchZone]): appointments already store it,
 * consultations and patients are converted from their epoch millis.
 */
class ReportService(private val db: Database) {
    /** The report of [clinic] from [from] to [to] (both included) as [clinic]'s caller may see it; no access-log line (no record opened). */
    fun report(clinic: Clinic, from: LocalDate, to: LocalDate): ClinicReport = transaction(db) { build(clinic, from, to) }

    /** The same report as CSV ([toCsv]), with an EXPORT line for the whole clinic (document "") by [by] (R-22). */
    fun csv(clinic: Clinic, from: LocalDate, to: LocalDate, by: String): String = transaction(db) {
        val csv = build(clinic, from, to).toCsv()
        logAccess(by, clinic.id, "", AccessAction.EXPORT)
        csv
    }

    // ponytail: counted in Kotlin over the range's rows; move to SQL GROUP BY if a clinic passes ~100k appointments a year.
    private fun build(clinic: Clinic, from: LocalDate, to: LocalDate): ClinicReport {
        val branch = clinic.myBranchId.takeIf { clinic.role == Role.BRANCH_HEAD }
        val zones = Branches.selectAll().where { Branches.clinicId eq clinic.id }.associate { it[Branches.id] to branchZone(it) }
        fun localDay(millis: Long, branchId: Long?) = Instant.ofEpochMilli(millis).atZone(zones[branchId] ?: branchZone(null)).toLocalDate().toKotlinLocalDate()
        // Ecuador is UTC-5 or UTC-6: a day either side of the range in UTC catches every local day in it.
        val lower = from.toJavaLocalDate().minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val upper = to.toJavaLocalDate().plusDays(2).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        fun inRange(d: LocalDate) = d in from..to

        val patients = Patients.selectAll().where {
            (Patients.clinicId eq clinic.id) and Patients.deletedAt.isNull() and (Patients.createdAt greaterEq lower) and (Patients.createdAt less upper) and
                (branch?.let { Patients.branchId eq it } ?: Op.TRUE)
        }.count { inRange(localDay(it[Patients.createdAt], it[Patients.branchId])) }

        // A correction (replacesId) is the same visit again, not a new one.
        val consultations = if (!clinic.myStaffType.seesClinical) null else Consultations.selectAll().where {
            (Consultations.clinicId eq clinic.id) and Consultations.replacesId.isNull() and
                (Consultations.attendedAt greaterEq lower) and (Consultations.attendedAt less upper) and
                (branch?.let { Consultations.branchId eq it } ?: Op.TRUE)
        }.count { inRange(localDay(it[Consultations.attendedAt], it[Consultations.branchId])) }

        val appointments = Appointments.selectAll().where {
            (Appointments.clinicId eq clinic.id) and (Appointments.start greaterEq from.atTime(0, 0).stored()) and
                (Appointments.start less to.plus(1, DateTimeUnit.DAY).atTime(0, 0).stored()) and
                (branch?.let { Appointments.branchId eq it } ?: Op.TRUE)
        }.map { Triple(LocalDateTime.parse(it[Appointments.start]).date, it[Appointments.professionalEmail], AppointmentStatus.valueOf(it[Appointments.status])) }

        val byDay = appointments.groupBy { it.first }
        val days = (0..from.daysUntil(to)).map { from.plus(it, DateTimeUnit.DAY) }.map { date ->
            val statuses = byDay[date].orEmpty().map { it.third }
            DayCount(
                date,
                scheduled = statuses.count { !it.isFinal },
                completed = statuses.count { it == AppointmentStatus.COMPLETED },
                cancelled = statuses.count { it == AppointmentStatus.CANCELLED },
                noShow = statuses.count { it == AppointmentStatus.NO_SHOW },
            )
        }
        val byProfessional = appointments.groupBy { it.second }
        val names = if (byProfessional.isEmpty()) emptyMap() else Users.selectAll().where { Users.email inList byProfessional.keys }
            .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
        val professionals = byProfessional.map { (email, rows) ->
            ProfessionalCount(email, names[email], rows.size, rows.count { it.third == AppointmentStatus.COMPLETED }, rows.count { it.third == AppointmentStatus.NO_SHOW })
        }.sortedWith(compareByDescending<ProfessionalCount> { it.total }.thenBy { it.email })
        return ClinicReport(from, to, branch, patients, consultations, days, professionals)
    }
}

/**
 * Under `/clinics/{id}`: `GET /reports?from=&to=` (a [ClinicReport]) and `GET /reports.csv?from=&to=` (the same as a
 * download, logged as EXPORT, R-22). The administrator and branch heads only (a worker gets 403, R-21); 400
 * `["RANGE_INVALID"]` for a missing, backwards or too long range ([reportRangeErrors]). Not inside `clinical { }`:
 * the counts are administrative, and the one clinical figure is hidden by [ReportService].
 */
fun Route.reportRoutes(service: ReportService) {
    suspend fun ApplicationCall.range(): Pair<LocalDate, LocalDate>? {
        if (clinic.role == Role.WORKER) return null.also { respond(HttpStatusCode.Forbidden) }
        val q = request.queryParameters
        val from = q["from"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val to = q["to"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (from == null || to == null || reportRangeErrors(from, to).isNotEmpty()) {
            return null.also { respond(HttpStatusCode.BadRequest, listOf(ReportError.RANGE_INVALID.name)) }
        }
        return from to to
    }
    get("/reports") {
        val (from, to) = call.range() ?: return@get
        call.respond(service.report(call.clinic, from, to))
    }
    get("/reports.csv") {
        val (from, to) = call.range() ?: return@get
        val csv = service.csv(call.clinic, from, to, call.owner)
        // R-40: the file name carries the dates only, no identifier.
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "reporte-$from-$to.csv").toString(),
        )
        call.respondText(csv, ContentType.Text.CSV.withCharset(Charsets.UTF_8))
    }
}
