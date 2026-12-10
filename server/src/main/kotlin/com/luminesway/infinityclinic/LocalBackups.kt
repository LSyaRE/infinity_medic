package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessLogAnchor
import com.luminesway.infinityclinic.audit.carryOverAccessLog
import com.luminesway.infinityclinic.audit.clinicsInLog
import com.luminesway.infinityclinic.audit.deriveAccessLogKey
import com.luminesway.infinityclinic.audit.setAccessLogKey
import com.luminesway.infinityclinic.audit.terminatedSince
import com.luminesway.infinityclinic.clinics.eraseClinic
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.backup.BackupStatus
import com.luminesway.infinityclinic.backup.Backups
import com.luminesway.infinityclinic.patients.reapplyErasures
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** R-32: days a `before-restore-*` copy is kept; it may still hold contacts erased since, so it doesn't stay forever. */
internal const val BEFORE_RESTORE_DAYS = 30L

/**
 * R-23: backups of the encrypted desktop database at [dbPath] in [dir], as `clinic-<date>_<time>.db.enc`.
 *
 * Made with `VACUUM INTO`, so each copy is encrypted with the same [key] as the database (T09). Each one is tested
 * before it counts: a temporary copy is opened with the key, must pass `PRAGMA integrity_check` and hold as many
 * patients as the database. Only the newest [KEEP] are kept; they are copies of the same database, not records,
 * so dropping old ones doesn't touch R-30. The current database, kept before a restore, is `before-restore-*.db.enc`
 * and is dropped after [BEFORE_RESTORE_DAYS] (R-32: it may hold contacts erased since). A restore doesn't undo an
 * erasure request (R-32): see [applyPendingRestore]. [anchor] holds the access log's checkpoints (F6, R-22).
 */
class LocalBackups(
    private val dbPath: String,
    private val key: String,
    private val dir: File,
    private val anchor: AccessLogAnchor? = null,
) : Backups {
    private val statusFile = File(dir, "last.txt")
    private val pendingFile = File(dir, "restore-pending.txt")

    override fun last(): BackupStatus? = statusFile.takeIf { it.exists() }?.readText()?.split('\t')?.let { (at, file, error) ->
        BackupStatus(at.toLong(), file.ifEmpty { null }, error.ifEmpty { null })
    }

    override fun names(): List<String> =
        dir.listFiles { f -> f.name.endsWith(SUFFIX) }.orEmpty().sortedByDescending { it.lastModified() }.map { it.name }

    @Synchronized
    override fun backUp(): BackupStatus {
        val now = System.currentTimeMillis()
        val status = try {
            BackupStatus(now, backUpAndVerify(LocalDateTime.now()).name, null)
        } catch (e: Exception) {
            BackupStatus(now, null, e.message ?: e.toString())
        }
        statusFile.writeText("${status.at}\t${status.file.orEmpty()}\t${status.error.orEmpty().replace('\t', ' ')}")
        return status
    }

    override fun backUpIfDue(): BackupStatus? {
        val today = "$PREFIX${LocalDate.now()}"
        return if (names().any { it.startsWith(today) }) null else backUp()
    }

    /** Writes the backup's name and, on the next line, [by] (R-22: the restore line names who asked for it). */
    override fun restoreOnNextStart(name: String, by: String) {
        require(File(dir, name).isFile && name.endsWith(SUFFIX)) { "no backup $name" }
        pendingFile.writeText("$name\n$by")
    }

    /**
     * Applies the restore asked for with [restoreOnNextStart], if any. Call it on start, before the database opens.
     * The current database is copied aside first. The backup is restored into a temporary file, and only once it
     * opens with the key does it replace the database, so a failure leaves the database as it was.
     *
     * R-32: every erasure request of the current database is answered again in the restored copy before it goes in
     * (see [reapplyErasures]), so a backup older than a request doesn't bring the contact back. The backups themselves
     * aren't changed: one taken before a request keeps the contact until it is dropped (only the newest [KEEP] stay),
     * and so does a `before-restore-*` copy taken before a request, until it is dropped after [BEFORE_RESTORE_DAYS].
     * Those are dropped here, on every start, after the restore (so an old copy asked for still restores).
     *
     * R-33 (C28): likewise, a clinic terminated after the backup was taken (its DELETE line is in the current log but
     * not in the backup's, see [terminatedSince]) is erased again from the restored copy with [eraseClinic], data and
     * access-log lines alike, so the restore doesn't bring it back; its DELETE line is then carried over.
     *
     * R-22: the access log isn't rolled back either. Lines the backup lacks are carried over from the current database
     * and the restore itself is logged, by who asked for it in [restoreOnNextStart] ([RESTORED_BY] for a request
     * written before it was recorded). If the current log doesn't verify, the restore goes on, but the copy is named
     * `before-restore-*-broken-log.db.enc`, dropped after [BEFORE_RESTORE_DAYS] like the others (R-32), and the log says so with an
     * [com.luminesway.infinityclinic.audit.AccessAction.LOG_BROKEN] line (see [carryOverAccessLog]).
     *
     * A09 (R-12): the restored copy gets a new [databaseEpoch] (see [renewEpoch]), so a sync forgets what its merge base
     * remembers instead of taking what the restore removed as deleted here and deleting it on the central server.
     */
    fun applyPendingRestore() {
        try {
            restorePending()
        } finally {
            dropExpiredBeforeRestore()
        }
    }

    private fun restorePending() {
        val pending = pendingFile.takeIf { it.exists() }?.readLines()?.map(String::trim) ?: return
        pendingFile.delete()
        val backup = pending.firstOrNull()?.let { File(dir, it) }?.takeIf { it.isFile } ?: return
        val by = pending.getOrNull(1)?.ifEmpty { null } ?: RESTORED_BY
        val db = File(dbPath)
        // Read before anything changes: if the current database can't be read, the restore stops here.
        val (erasures, log, intact) = if (db.exists()) {
            val currentDb = connectKeyed(dbPath)
            // F6: each clinic from its latest checkpoint (after a key change the whole chain no longer recomputes).
            val verified = anchor?.let { a -> clinicsInLog(currentDb).all { verifyAccessLog(currentDb, it, a.latest(it)) } }
            transaction(currentDb) { Triple(ErasureRequests.selectAll().toList(), AccessLogTable.selectAll().toList(), verified ?: verifyAccessLog(currentDb)) }
        } else Triple(emptyList<ResultRow>(), emptyList<ResultRow>(), true)
        val current = File(dir, "$BEFORE_RESTORE${STAMP.format(LocalDateTime.now())}${if (intact) "" else BROKEN_LOG}$SUFFIX")
        if (db.exists()) {
            open(dbPath).use { it.patients() } // rolls back a hot journal left by a crash, so the copy is whole
            db.copyTo(current)
        }
        val restored = File(dir, "${backup.name}.restoring").apply { delete() }
        try {
            backup.copyTo(restored)
            val restoredDb = connectKeyed(restored.path) // F6: the carried lines and the RESTORE are keyed too
            reapplyErasures(restoredDb, erasures)
            transaction(restoredDb) { terminatedSince(log).forEach(::eraseClinic) }
            carryOverAccessLog(restoredDb, log, by, brokenCopy = current.name.removePrefix(BEFORE_RESTORE).removeSuffix(SUFFIX).takeUnless { intact })
            renewEpoch(restoredDb)
            open(restored.path).use { it.patients() }
            Files.move(restored.toPath(), db.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            restored.delete()
        }
        // F6: the restored chains have other ids and hashes than the last checkpoints; verified whole, from here on.
        anchor?.let { a -> connectKeyed(dbPath).let { d -> clinicsInLog(d).forEach { a.write(d, it, fromStart = true) } } }
    }

    /**
     * R-32: drops `before-restore-*` copies older than [BEFORE_RESTORE_DAYS], broken-log ones too: they hold contacts
     * erased since. The LOG_BROKEN line stays in the log as the record of the tamper (R-22).
     */
    private fun dropExpiredBeforeRestore() {
        val oldest = System.currentTimeMillis() - Duration.ofDays(BEFORE_RESTORE_DAYS).toMillis()
        dir.listFiles { f -> f.name.startsWith(BEFORE_RESTORE) && f.name.endsWith(SUFFIX) }
            .orEmpty().filter { it.lastModified() < oldest }.forEach { it.delete() }
    }

    private fun backUpAndVerify(now: LocalDateTime): File {
        dir.mkdirs()
        val target = File(dir, "$PREFIX${STAMP.format(now)}$SUFFIX")
        val tmp = File(dir, "${target.name}.tmp").apply { delete() }
        // ponytail: counted just before the copy, so a patient saved in between fails the check; the next one passes.
        val expected = open(dbPath).use { c ->
            c.patients().also { _ -> c.createStatement().use { it.execute("VACUUM INTO '${tmp.path.replace("'", "''")}'") } }
        }
        try {
            check(isEncryptedDatabase(tmp)) { "the backup is not encrypted" }
            verify(tmp, expected)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
        dir.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }.orEmpty()
            .sortedByDescending { it.name }.drop(KEEP).forEach { it.delete() }
        return target
    }

    /** Restores [backup] into a temporary file and checks it: whole, readable with the key, same patient count. */
    private fun verify(backup: File, expected: Int) {
        val copy = File.createTempFile("clinic-verify", SUFFIX)
        try {
            backup.copyTo(copy, overwrite = true)
            open(copy.path).use { c ->
                val integrity = c.createStatement().use { s -> s.executeQuery("PRAGMA integrity_check").use { it.next(); it.getString(1) } }
                check(integrity == "ok") { "integrity check failed: $integrity" }
                val found = c.patients()
                check(found == expected) { "the backup has $found patients, the database $expected" }
            }
        } finally {
            copy.delete()
        }
    }

    /** The database at [path] with its access-log key registered (F6, R-22), or its keyed lines wouldn't verify. */
    private fun connectKeyed(path: String) = connectDatabase(path, key).also { setAccessLogKey(it, deriveAccessLogKey(key)) }

    private fun open(path: String): Connection = DriverManager.getConnection("jdbc:sqlite:$path", cipherProperties(key))

    private fun Connection.patients(): Int =
        createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM patients").use { it.next(); it.getInt(1) } }

    private companion object {
        const val PREFIX = "clinic-"
        const val SUFFIX = ".db.enc"
        const val KEEP = 30
        const val BEFORE_RESTORE = "before-restore-"
        /** Ends the name of a `before-restore-*` copy whose access log didn't verify (R-22): kept as evidence. */
        const val BROKEN_LOG = "-broken-log"
        /** Who the access log names for a restore whose request, written by an older version, doesn't say who asked. */
        const val RESTORED_BY = "system"
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
    }
}
