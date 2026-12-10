package com.luminesway.infinityclinic.audit

import com.luminesway.infinityclinic.AccessLogTable
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException

/**
 * R-22 (F6): one checkpoint of a clinic's access-log chain: its newest line ([lastId], [hash]; 0 and "" when it had
 * none) at [at], whether the chain verified ([intact]), and [mac], the HMAC of all that with the clinic's key
 * ([clinicKey]), empty without a key. Exported with the clinic's data (R-33, `bitacora-anclas.json`).
 */
@Serializable
data class Checkpoint(val clinicId: Long, val lastId: Long, val hash: String, val at: Long, val intact: Boolean, val mac: String = "")

/**
 * R-22 (F6): checkpoints of each clinic's access-log chain kept outside the database, in `access-log-anchor.txt` in
 * [dir], one line `clinic_id;last_id;hash;at;ok|broken;mac` per clinic and pass, only ever appended.
 *
 * What it catches that the chain can't: the newest lines of a clinic removed with its head moved back, or the whole
 * log redone, since the line a checkpoint names is then gone or has another hash ([verifyAccessLog] with `since`).
 * It also lets a clinic be verified from its latest checkpoint instead of from its first line. What it doesn't: a
 * rewrite before the first checkpoint, or by someone who can also rewrite this file with the key; a line without a
 * valid [Checkpoint.mac] is read as not intact. The lines hold no personal data (clinic id, line id, hash, time), so
 * they aren't a copy of the clinic for R-33.
 *
 * [key] is the database's access-log key (the master, see [setAccessLogKey]). An unreadable or unwritable folder is
 * logged (without data) and verification falls back to the chain alone; it never stops the server.
 *
 * ponytail: the anchor lives on this machine/volume; a copy sent off-site (operator e-mail, F13 C05) is the real external anchor.
 * ponytail: one line per clinic and hour (~45k a year for 5 clinics); latest() reads the whole file, keep only the newest per clinic if it grows.
 */
class AccessLogAnchor(private val dir: File, private val key: ByteArray?) {
    private val file = File(dir, "access-log-anchor.txt")
    private val log = LoggerFactory.getLogger(AccessLogAnchor::class.java)

    /** [clinicId]'s newest checkpoint; null if it has none or the file can't be read. */
    fun latest(clinicId: Long): Checkpoint? = all(clinicId).lastOrNull()

    /** Every checkpoint of [clinicId], oldest first (for the export, R-33). One whose mac doesn't match is not intact. */
    @Synchronized
    fun all(clinicId: Long): List<Checkpoint> = try {
        if (!file.exists()) emptyList() else file.readLines().mapNotNull(::parse).filter { it.clinicId == clinicId }
    } catch (e: IOException) {
        log.warn("Access log anchor can't be read (R-22): {}", e.javaClass.simpleName)
        emptyList()
    }

    /**
     * Verifies [clinicId]'s chain from its latest checkpoint and appends a new one with the result. [fromStart] after a
     * termination or a restore: the clinic's ids and hashes changed legitimately, so the previous checkpoint's line
     * isn't required, but the whole chain from "" is. Null if the file can't be written.
     */
    fun write(db: Database, clinicId: Long, fromStart: Boolean = false, now: Long = System.currentTimeMillis()): Checkpoint? =
        transaction(db) { append(clinicId, verifyAccessLog(db, clinicId, if (fromStart) null else latest(clinicId)), now) }

    /**
     * Appends a checkpoint with [intact] as given, without verifying: for when the key changed and the chain up to here
     * was verified with the old one (A14, restoring on another computer). From here on it verifies from this checkpoint.
     */
    fun writeAsIs(db: Database, clinicId: Long, intact: Boolean, now: Long = System.currentTimeMillis()): Checkpoint? =
        transaction(db) { append(clinicId, intact, now) }

    // Runs in the caller's transaction, so the newest line is the one just verified.
    @Synchronized
    private fun append(clinicId: Long, intact: Boolean, now: Long): Checkpoint? {
        val last = AccessLogTable.selectAll().where { AccessLogTable.clinicId eq clinicId }
            .orderBy(AccessLogTable.id, SortOrder.DESC).limit(1).singleOrNull()
        val cp = Checkpoint(clinicId, last?.get(AccessLogTable.id) ?: 0, last?.get(AccessLogTable.hash).orEmpty(), now, intact)
            .let { it.copy(mac = macOf(it)) }
        return try {
            dir.mkdirs()
            file.appendText("${cp.text()};${cp.mac}\n")
            cp
        } catch (e: IOException) {
            log.warn("Access log anchor can't be written (R-22): {}", e.javaClass.simpleName)
            null
        }
    }

    private fun Checkpoint.text() = "$clinicId;$lastId;$hash;$at;${if (intact) "ok" else "broken"}"

    private fun macOf(cp: Checkpoint) = key?.let { hashOfText(cp.text(), clinicKey(it, cp.clinicId)) }.orEmpty()

    // ponytail: a malformed line is skipped (it names no clinic for sure); a truncated last line then hides one pass.
    private fun parse(line: String): Checkpoint? {
        val f = line.split(';')
        if (f.size != 6) return null
        val cp = Checkpoint(
            f[0].toLongOrNull() ?: return null, f[1].toLongOrNull() ?: return null, f[2],
            f[3].toLongOrNull() ?: return null, f[4] == "ok", f[5],
        )
        return if (key != null && cp.mac != macOf(cp)) cp.copy(intact = false) else cp
    }
}
