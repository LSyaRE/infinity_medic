package com.luminesway.infinityclinic

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** A07, R-23: the central server's database settings come from the environment and must be a TLS PostgreSQL URL. */
class CentralDbTest {
    private val pg = "jdbc:postgresql://db.example.ec:5432/clinic?sslmode=verify-full"

    @Test
    fun productionNeedsPostgres() {
        assertContains(assertFailsWith<ConfigError> { centralDb(emptyMap(), development = false) }.message!!, "CLINIC_DB_URL")
    }

    @Test
    fun developmentFallsBackToTheSqliteFile() = assertNull(centralDb(emptyMap(), development = true))

    @Test
    fun onlyPostgresUrls() {
        assertFailsWith<ConfigError> { centralDb(mapOf("CLINIC_DB_URL" to "jdbc:sqlite:x.db"), false) }
    }

    @Test
    fun remoteDatabaseNeedsTls() {
        assertFailsWith<ConfigError> { centralDb(mapOf("CLINIC_DB_URL" to "jdbc:postgresql://db.example.ec/clinic"), false) }
        assertFailsWith<ConfigError> { centralDb(mapOf("CLINIC_DB_URL" to "jdbc:postgresql://db.example.ec/clinic?sslmode=prefer"), false) }
    }

    @Test
    fun localDatabaseMayGoWithoutTls() =
        assertEquals(5, centralDb(mapOf("CLINIC_DB_URL" to "jdbc:postgresql://postgres:5432/clinic"), false)!!.poolSize)

    @Test
    fun credentialsAndPoolSizeComeFromTheEnvironment() {
        val db = centralDb(mapOf("CLINIC_DB_URL" to pg, "CLINIC_DB_USER" to "clinic", "CLINIC_DB_PASSWORD" to "s3cret", "CLINIC_DB_POOL" to "3"), false)!!
        assertEquals(Triple("clinic", "s3cret", 3), Triple(db.user, db.password, db.poolSize))
        assertFailsWith<ConfigError> { centralDb(mapOf("CLINIC_DB_URL" to pg, "CLINIC_DB_POOL" to "0"), false) }
        assertFailsWith<ConfigError> { centralDb(mapOf("CLINIC_DB_URL" to pg, "CLINIC_DB_POOL" to "many"), false) }
    }

    @Test
    fun thePasswordNeverShowsInLogs() = assertEquals(false, "s3cret" in CentralDb(pg, "clinic", "s3cret").toString())

    /** R-22 (F6): the access-log key is required outside development, as 64 hex characters. */
    @Test
    fun accessLogKeyIsRequiredOutsideDevelopment() {
        assertContains(assertFailsWith<ConfigError> { accessLogKey(emptyMap(), development = false) }.message!!, "ACCESS_LOG_KEY")
    }

    @Test
    fun developmentMayRunUnkeyed() = assertNull(accessLogKey(emptyMap(), development = true))

    @Test
    fun accessLogKeyMustBe64Hex() {
        assertEquals(32, accessLogKey(mapOf("ACCESS_LOG_KEY" to "ab".repeat(32)), false)!!.size)
        assertFailsWith<ConfigError> { accessLogKey(mapOf("ACCESS_LOG_KEY" to "abc"), true) }
        assertFailsWith<ConfigError> { accessLogKey(mapOf("ACCESS_LOG_KEY" to "zz".repeat(32)), true) }
    }
}
