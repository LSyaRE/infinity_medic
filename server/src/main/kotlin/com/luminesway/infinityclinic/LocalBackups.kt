package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.carryOverAccessLog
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * R-23: backups of the encrypted desktop database at [dbPath] in [dir], as `clinic-<date>_<time>.db.enc`.
 *
 * Made with `VACUUM INTO`, so each copy is encrypted with the same [key] as the database (T09). Each one is tested
 * before it counts: a temporary copy is opened with the key, must pass `PRAGMA integrity_check` and hold as many
 * patients as the database. Only the newest [KEEP] are kept; they are copies of the same database, not records,
 * so dropping old ones doesn't touch R-30. The current database, kept before a restore, is `before-restore-*.db.enc`
 * and is never dropped. A restore doesn't undo an erasure request (R-32): see [applyPendingRestore].
 */
class LocalBackups(private val dbPath: String, private val key: String, private val dir: File) : Backups {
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

    override fun restoreOnNextStart(name: String) {
        require(File(dir, name).isFile && name.endsWith(SUFFIX)) { "no backup $name" }
        pendingFile.writeText(name)
    }

    /**
     * Applies the restore asked for with [restoreOnNextStart], if any. Call it on start, before the database opens.
     * The current database is copied aside first. The backup is restored into a temporary file, and only once it
     * opens with the key does it replace the database, so a failure leaves the database as it was.
     *
     * R-32: every erasure request of the current database is answered again in the restored copy before it goes in
     * (see [reapplyErasures]), so a backup older than a request doesn't bring the contact back. The backups themselves
     * aren't changed: one taken before a request keeps the contact until it is dropped (only the newest [KEEP] stay),
     * and so does a `before-restore-*` copy taken before a request, which is never dropped.
     *
     * R-22: the access log isn't rolled back either. Lines the backup lacks are carried over from the current database
     * and the restore itself is logged, by [RESTORED_BY] (see [carryOverAccessLog]).
     */
    fun applyPendingRestore() {
        val name = pendingFile.takeIf { it.exists() }?.readText()?.trim() ?: return
        pendingFile.delete()
        val backup = File(dir, name).takeIf { it.isFile } ?: return
        val db = File(dbPath)
        val current = File(dir, "before-restore-${STAMP.format(LocalDateTime.now())}$SUFFIX")
        // Read before anything changes: if the current database can't be read, the restore stops here.
        val (erasures, log) = if (db.exists()) {
            transaction(connectDatabase(dbPath, key)) { ErasureRequests.selectAll().toList() to AccessLogTable.selectAll().toList() }
        } else emptyList<ResultRow>() to emptyList()
        if (db.exists()) {
            open(dbPath).use { it.patients() } // rolls back a hot journal left by a crash, so the copy is whole
            db.copyTo(current)
        }
        val restored = File(dir, "$name.restoring").apply { delete() }
        try {
            backup.copyTo(restored)
            val restoredDb = connectDatabase(restored.path, key)
            reapplyErasures(restoredDb, erasures)
            carryOverAccessLog(restoredDb, log, RESTORED_BY)
            open(restored.path).use { it.patients() }
            Files.move(restored.toPath(), db.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            restored.delete()
        }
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

    private fun open(path: String): Connection = DriverManager.getConnection("jdbc:sqlite:$path", cipherProperties(key))

    private fun Connection.patients(): Int =
        createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM patients").use { it.next(); it.getInt(1) } }

    private companion object {
        const val PREFIX = "clinic-"
        const val SUFFIX = ".db.enc"
        const val KEEP = 30
        /** Who the access log names for a restore: it runs on start, before anyone signs in, and the request doesn't say who. */
        const val RESTORED_BY = "system"
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
    }
}
