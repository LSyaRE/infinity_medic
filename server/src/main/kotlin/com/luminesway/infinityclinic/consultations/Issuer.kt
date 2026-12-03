package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.auth.Profession
import com.luminesway.infinityclinic.patients.professionLabel
import com.luminesway.infinityclinic.pdf.PdfWriter
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.selectAll

/**
 * R-11, R-42: the professional details of whoever issued a document (prescription, rest certificate), copied from
 * their profile when it was issued, so the document reads the same after they edit it. [profession] is a
 * [Profession] name.
 */
internal data class Issuer(
    val name: String?,
    val profession: String?,
    val specialty: String?,
    val cedula: String?,
    val acessRegistration: String?,
    val phone: String?,
)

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

/** R-42: the «Profesional» block of a document's PDF, from the copy taken when it was issued. */
internal fun PdfWriter.issuerSection(i: Issuer, authorEmail: String) {
    heading("Profesional")
    field("Nombre", i.name ?: authorEmail)
    field("Profesión", i.profession?.let { professionLabel(Profession.valueOf(it)) })
    field("Especialidad", i.specialty)
    field("Cédula", i.cedula)
    field("Registro ACESS", i.acessRegistration)
    field("Teléfono", i.phone)
}
