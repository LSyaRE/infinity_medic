package com.luminesway.infinityclinic.medications

import com.luminesway.infinityclinic.Medications
import org.jetbrains.exposed.v1.jdbc.batchInsert
import java.sql.Connection
import java.util.UUID

/** One presentation of the base list (`/medications/base.csv`); no brand: the base list is by generic name. */
internal data class SeedRow(
    val generic: String, val concentration: String, val form: String, val route: String, val unit: String,
    val antimicrobial: Boolean,
)

/**
 * Primary-care presentations from Ecuador's CNMB (see the CSV's first line for the edition); a professional must review
 * it before real use. R-43 §1.3: no psychotropics or narcotics here, those need the special prescription.
 */
internal val BASE_MEDICATIONS: List<SeedRow> by lazy {
    val text = object {}.javaClass.getResourceAsStream("/medications/base.csv")!!.bufferedReader(Charsets.UTF_8).readText()
    text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.drop(1).map { line ->
        val f = splitCsv(line)
        SeedRow(f[0], f[1], f[2], f[3], f[4], f[5].toBooleanStrict())
    }
}

/** Splits one CSV line on commas; a field in double quotes may hold commas. No escaped quotes: the list has none. */
private fun splitCsv(line: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quoted = false
    for (ch in line) when {
        ch == '"' -> quoted = !quoted
        ch == ',' && !quoted -> { out += cur.toString(); cur.clear() }
        else -> cur.append(ch)
    }
    return out + cur.toString()
}

/**
 * The uid of a base row in a clinic: name-based, so seeding twice (or on two servers) gives the same rows and sync
 * never sees duplicates (a UUID v3, which [com.luminesway.infinityclinic.isValidUid] accepts).
 */
internal fun seedUid(clinicUid: String, row: SeedRow): String =
    UUID.nameUUIDFromBytes("$clinicUid|${row.generic}|${row.concentration}|${row.form}".toByteArray()).toString()

/** R-31: rows are written by this e-mail-less marker, not by a user. */
private const val SEED_AUTHOR = "sistema"

/**
 * Copies the base list into a new clinic, in the caller's transaction. Seeded rows carry `updatedAt = 0`: sync lets the
 * newest write win, so any real edit beats an untouched seed whichever server seeded last.
 */
internal fun seedMedications(clinicId: Long, clinicUid: String) {
    Medications.batchInsert(BASE_MEDICATIONS) { r ->
        this[Medications.uid] = seedUid(clinicUid, r)
        this[Medications.clinicId] = clinicId
        this[Medications.genericName] = r.generic
        this[Medications.concentration] = r.concentration
        this[Medications.form] = r.form
        this[Medications.route] = r.route
        this[Medications.unit] = r.unit
        this[Medications.antimicrobial] = r.antimicrobial
        this[Medications.updatedAt] = 0
        this[Medications.updatedBy] = SEED_AUTHOR
    }
}

/**
 * The same for every existing clinic, in plain JDBC because Flyway migrations have no Exposed (used by both `V4`).
 * Only inserts; it touches no clinical row (R-12). Rows get `updatedAt = 0`, see [seedMedications].
 */
internal fun seedAllClinics(connection: Connection) {
    val clinics = connection.createStatement().use { s ->
        s.executeQuery("SELECT id, uid FROM clinics").use { rs -> buildList { while (rs.next()) add(rs.getLong(1) to rs.getString(2)) } }
    }
    connection.prepareStatement(
        "INSERT INTO medications (uid, clinic_id, generic_name, concentration, form, route, unit, antimicrobial, hidden, updated_at, updated_by) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
    ).use { ps ->
        for ((id, uid) in clinics) for (r in BASE_MEDICATIONS) {
            ps.setString(1, seedUid(uid, r)); ps.setLong(2, id); ps.setString(3, r.generic); ps.setString(4, r.concentration)
            ps.setString(5, r.form); ps.setString(6, r.route); ps.setString(7, r.unit); ps.setBoolean(8, r.antimicrobial)
            ps.setBoolean(9, false); ps.setLong(10, 0); ps.setString(11, SEED_AUTHOR)
            ps.addBatch()
        }
        ps.executeBatch()
    }
}
