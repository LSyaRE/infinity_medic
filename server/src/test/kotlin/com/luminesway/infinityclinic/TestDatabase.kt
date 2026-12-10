package com.luminesway.infinityclinic

import org.jetbrains.exposed.v1.jdbc.Database
import org.postgresql.ds.PGSimpleDataSource
import java.io.File
import java.sql.DriverManager
import java.util.UUID

/** Postgres URL for the suite (CI), e.g. jdbc:postgresql://localhost:5432/postgres?user=postgres&password=postgres. Null: SQLite. */
val testPostgresUrl: String? = System.getenv("CLINIC_TEST_PG_URL")?.takeIf { it.isNotBlank() }

/** A fresh database per test: a temp SQLite file, or a new schema in [testPostgresUrl]. Never ./clinic.db. */
fun testDatabase(): Database = testPostgresUrl?.let { url ->
    val schema = "t" + UUID.randomUUID().toString().replace("-", "")
    DriverManager.getConnection(url).use { it.createStatement().execute("CREATE SCHEMA $schema") }
    // No pool in tests: one per test would run the server out of connections.
    connectPostgres(PGSimpleDataSource().apply { setURL("$url${if ('?' in url) '&' else '?'}currentSchema=$schema") })
} ?: testDatabaseSqlite()

/** A fresh SQLite file, deleted when the JVM exits, whatever [testPostgresUrl] says. */
fun testDatabaseSqlite(): Database = connectDatabase(File.createTempFile("clinic-test", ".db").apply { deleteOnExit() }.path)

/** Skips the calling test unless the suite runs against Postgres (JUnit 4 has no tags). */
fun requirePostgres() = org.junit.Assume.assumeTrue("needs CLINIC_TEST_PG_URL", testPostgresUrl != null)
