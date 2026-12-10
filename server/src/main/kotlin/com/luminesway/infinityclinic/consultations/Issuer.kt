package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.clinics.owner
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import com.luminesway.infinityclinic.patients.SYNC_EDITED_AT_HEADER
import com.luminesway.infinityclinic.patients.SYNC_EDITED_BY_HEADER
import com.luminesway.infinityclinic.patients.SYNC_PULL_HEADER
import com.luminesway.infinityclinic.patients.professionLabel
import com.luminesway.infinityclinic.pdf.PdfWriter
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.selectAll

/**
 * R-22 (A02): whether a desktop sync asked for this clinical listing ([SYNC_PULL_HEADER]), so the read is logged as a
 * daily SYNC_PULL. Open to anyone who already sees the records: it skips no check, only how the read is logged, and
 * the line keeps the caller's e-mail.
 */
internal val ApplicationCall.syncPull: Boolean get() = request.headers[SYNC_PULL_HEADER] == "1"

/**
 * S05, R-11: the original creation time a desktop sync declares in [SYNC_CREATED_AT_HEADER] for a record its account
 * made on another server, or null for an ordinary create (the server's clock then). [author] is the record's author
 * there: it must be the signed-in account, so nobody records in someone else's name, and the time can't be in the
 * future. Anything else is a 400. The row also keeps when the copy arrived (received_at), and the CREATE in the access
 * log (R-22) has the server's clock, so a declared time never hides when the server really got it.
 *
 * F1 T6: honoured for whoever may create the record (the route checks that first): members sync their own records
 * too. Only the caller's own records, never in the future; a back-dated one stays visible through received_at and
 * the history PDF's "sincronizada el…" note (A05, R-11, R-22). Pinned by `SyncHeadersTest`.
 */
internal fun ApplicationCall.syncedCreatedAt(author: String?): Long? {
    val sent = request.headers[SYNC_CREATED_AT_HEADER] ?: return null
    val at = sent.toLongOrNull()
    val latest = System.currentTimeMillis() + ATTENDED_AT_CLOCK_SKEW.inWholeMilliseconds
    if (at == null || at <= 0 || at > latest || author != owner) throw BadRequestException("Invalid $SYNC_CREATED_AT_HEADER")
    return at
}

/** A10, R-11: who and when a desktop sync declares for the last edit of a patient. */
data class SyncedEdit(val by: String, val at: Long)

/**
 * A10, R-11: the edit a desktop sync declares in [SYNC_EDITED_BY_HEADER] and [SYNC_EDITED_AT_HEADER] (both or
 * neither), or null for an ordinary edit. Same rules as [syncedCreatedAt]: honoured for whoever may edit the patient
 * (the route checks that first), members included, but only for the caller's own edit and never in the future
 * (F1 T6). That it isn't before the patient's stored history is checked by the service. Anything else is a 400.
 */
internal fun ApplicationCall.syncedEdit(): SyncedEdit? {
    val by = request.headers[SYNC_EDITED_BY_HEADER]
    val sent = request.headers[SYNC_EDITED_AT_HEADER]
    if (by == null && sent == null) return null
    val at = sent?.toLongOrNull()
    val latest = System.currentTimeMillis() + ATTENDED_AT_CLOCK_SKEW.inWholeMilliseconds
    if (at == null || at <= 0 || at > latest || by != owner) throw BadRequestException("Invalid $SYNC_EDITED_BY_HEADER/$SYNC_EDITED_AT_HEADER")
    return SyncedEdit(by, at)
}

/**
 * The [Issuer] copy for a new document by [email]: on a sync ([synced]) the one taken when it was issued on the other
 * server, so it isn't taken again here; otherwise, or if it names no known profession, [email]'s profile now.
 */
internal fun Issuer?.orProfileOf(email: String, synced: Boolean): Issuer =
    this?.takeIf { synced && (profession == null || Profession.entries.any { it.name == profession }) } ?: issuerOf(email)

/** [email]'s profile now, as an [Issuer]. Runs in the caller's transaction. */
internal fun issuerOf(email: String): Issuer {
    val u = Users.selectAll().where { Users.email eq email }.singleOrNull()
    return Issuer(
        u?.get(Users.name)?.trim()?.ifEmpty { null }, u?.get(Users.profession), u?.get(Users.specialty),
        u?.get(Users.cedula), u?.get(Users.acessRegistration), u?.get(Users.phone),
    )
}

/**
 * The [Issuer] copy's columns in a document [table], same sizes as in [Users]. Nullable: rows from before the copy
 * have none (see [issuer]). Also listed in `connectDatabase`'s addMissing for tables that already existed.
 */
internal class IssuerColumns(table: Table) {
    val name = with(table) { varchar("issuer_name", 80).nullable() }
    val profession = with(table) { varchar("issuer_profession", 16).nullable() }
    val specialty = with(table) { varchar("issuer_specialty", 80).nullable() }
    val cedula = with(table) { varchar("issuer_cedula", 10).nullable() }
    val acessRegistration = with(table) { varchar("issuer_acess_registration", 80).nullable() }
    val phone = with(table) { varchar("issuer_phone", 80).nullable() }

    fun write(row: UpdateBuilder<*>, i: Issuer) {
        row[name] = i.name
        row[profession] = i.profession
        row[specialty] = i.specialty
        row[cedula] = i.cedula
        row[acessRegistration] = i.acessRegistration
        row[phone] = i.phone
    }
}

/** The copy stored in [row]; for a row from before the copy (all empty), [authorEmail]'s profile now. */
internal fun ResultRow.issuer(columns: IssuerColumns, authorEmail: String): Issuer =
    Issuer(
        this[columns.name], this[columns.profession], this[columns.specialty],
        this[columns.cedula], this[columns.acessRegistration], this[columns.phone],
    ).takeIf { it != Issuer(null, null, null, null, null, null) } ?: issuerOf(authorEmail)

/**
 * R-42: the «Profesional» block of a document's PDF, from the copy taken when it was issued. [specialtyLabel]: the rest
 * certificate says the specialty is self-declared (R-44, F3).
 */
internal fun PdfWriter.issuerSection(i: Issuer, authorEmail: String, specialtyLabel: String = "Especialidad") {
    heading("Profesional")
    field("Nombre", i.name ?: authorEmail)
    field("Profesión", i.profession?.let { professionLabel(Profession.valueOf(it)) })
    field(specialtyLabel, i.specialty)
    field("Cédula", i.cedula)
    field("Registro ACESS", i.acessRegistration)
    field("Teléfono", i.phone)
}
