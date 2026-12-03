package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.backup.BackupStatus
import com.luminesway.infinityclinic.backup.Backups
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
 * and is never dropped.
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
     * The current database is copied aside first; if the restored copy doesn't open with the key, it is put back.
     */
    fun applyPendingRestore() {
        val name = pendingFile.takeIf { it.exists() }?.readText()?.trim() ?: return
        pendingFile.delete()
        val backup = File(dir, name).takeIf { it.isFile } ?: return
        val db = File(dbPath)
        val current = File(dir, "before-restore-${STAMP.format(LocalDateTime.now())}$SUFFIX")
        if (db.exists()) {
            open(dbPath).use { it.patients() } // rolls back a hot journal left by a crash, so the copy is whole
            db.copyTo(current)
        }
        try {
            backup.copyTo(db, overwrite = true)
            open(dbPath).use { it.patients() }
        } catch (e: Exception) {
            if (current.exists()) current.copyTo(db, overwrite = true)
            throw e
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
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
    }
}
