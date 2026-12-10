package com.luminesway.infinityclinic

import java.io.File
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A07: the desktop's SQLite schema is Flyway's, and a migration only runs after a backup (R-23). */
class MigrationsTest {
    private fun file() = File.createTempFile("mig", ".db").apply { deleteOnExit() }.path
    private val withNote = "$SQLITE_MIGRATIONS,classpath:db/test-migration/sqlite"

    private fun <T> query(path: String, sql: String, read: (java.sql.ResultSet) -> T): T =
        DriverManager.getConnection("jdbc:sqlite:$path").use { c -> c.createStatement().executeQuery(sql).use(read) }

    private fun columns(path: String) = query(path, "PRAGMA table_info(patients)") { r -> buildList { while (r.next()) add(r.getString("name")) } }

    private fun hasHistory(path: String) = query(path, "SELECT 1 FROM sqlite_master WHERE name = 'flyway_schema_history'") { it.next() }

    @Test
    fun newDatabaseIsBuiltByFlyway() {
        val p = file()
        connectDatabase(p)
        assertTrue("document_type" in columns(p))
        assertTrue(hasHistory(p))
    }

    @Test
    fun pendingMigrationRunsOnceAfterABackup() {
        val p = file()
        var backups = 0
        connectDatabase(p) { backups++ } // V1 on a new file: nothing to back up yet
        connectDatabase(p, migrations = withNote) { backups++ }
        connectDatabase(p, migrations = withNote) { backups++ }
        assertTrue("note" in columns(p))
        assertEquals(1, backups) // only the test migration (V900) ran on data; the third start has nothing pending
    }

    @Test
    fun failedMigrationRollsBack() {
        val p = file()
        connectDatabase(p)
        assertFails { connectDatabase(p, migrations = "$SQLITE_MIGRATIONS,classpath:db/failing-migration/sqlite") }
        assertFalse("x" in columns(p))
    }

    @Test
    fun failingBackupStopsMigrations() {
        val p = file()
        connectDatabase(p)
        assertFails { connectDatabase(p, migrations = withNote) { error("disk full") } }
        assertFalse("note" in columns(p))
    }
}
