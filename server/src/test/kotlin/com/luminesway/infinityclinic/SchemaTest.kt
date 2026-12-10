package com.luminesway.infinityclinic

import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A07: Flyway's schema and the Exposed tables never drift apart. Runs on SQLite, and on Postgres too when
 * CLINIC_TEST_PG_URL is set (see [testDatabase]): a table or column added to Exposed without its migration in both
 * `db/migration/` folders fails here.
 */
class SchemaTest {
    @Test
    fun migrationsLeaveNothingForExposedToChange() {
        val db = testDatabase()
        val missing = transaction(db) { SchemaUtils.statementsRequiredToActualizeScheme(*ALL_TABLES) }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun sqliteMigrationsMatchToo() {
        val db = testDatabaseSqlite()
        assertEquals(emptyList(), transaction(db) { SchemaUtils.statementsRequiredToActualizeScheme(*ALL_TABLES) })
    }
}
