package com.luminesway.infinityclinic

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.jdbc.Database
import java.net.URI
import java.sql.Connection
import javax.sql.DataSource

/** Flyway folder of the central server's PostgreSQL migrations (A07). */
const val POSTGRES_MIGRATIONS = "classpath:db/migration/postgres"

/**
 * The central server's database (A07): migrates [dataSource] with Flyway, then opens it for Exposed. Works the same on
 * a managed PostgreSQL (AWS RDS) and on the clinic's own server over a VPN or tunnel: nothing here is provider-specific.
 *
 * SERIALIZABLE like the desktop's SQLite, so read-then-write code (patient versions, the access log head; R-12, R-22)
 * stays correct without explicit locks: Postgres aborts one of two conflicting transactions and Exposed retries it.
 * [migrate] false opens it as it is (a restored copy being checked).
 */
fun connectPostgres(dataSource: DataSource, migrations: String = POSTGRES_MIGRATIONS, migrate: Boolean = true): Database {
    if (migrate) migrate(dataSource, migrations)
    val db = Database.connect(dataSource, databaseConfig = DatabaseConfig {
        defaultIsolationLevel = Connection.TRANSACTION_SERIALIZABLE
        defaultMaxAttempts = 5
    })
    if (migrate) ensureEpoch(db)
    return db
}

/**
 * Where the central server's PostgreSQL is: from CLINIC_DB_URL, CLINIC_DB_USER, CLINIC_DB_PASSWORD and CLINIC_DB_POOL
 * (see [centralDb]). [toString] hides the password, so it can be logged.
 */
data class CentralDb(val url: String, val user: String?, val password: String?, val poolSize: Int = 5) {
    override fun toString() = "CentralDb(url=$url, user=$user, poolSize=$poolSize)"
}

/** A wrong or missing setting found at start-up: the server prints it and exits instead of starting half-configured. */
class ConfigError(message: String) : IllegalStateException(message)

/** Hosts reached without leaving the machine or the Docker network (`postgres` is the compose service, F2 T3). */
private val LOCAL_DB_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]", "postgres")
private val TLS_MODES = setOf("require", "verify-ca", "verify-full")

/**
 * The central server's [CentralDb] from [env] (A07). Without CLINIC_DB_URL: null in [development] (the SQLite file of
 * [connectDatabase]), a [ConfigError] otherwise. The URL must be `jdbc:postgresql://`; R-23 (in transit): one to
 * another host must ask for TLS with `sslmode=require|verify-ca|verify-full` (`verify-full` recommended). CLINIC_DB_POOL
 * is 1..50, 5 by default (1–5 clinics on one instance).
 */
fun centralDb(env: Map<String, String>, development: Boolean): CentralDb? {
    val url = env["CLINIC_DB_URL"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (development) return null else throw ConfigError("CLINIC_DB_URL is required: the PostgreSQL JDBC URL of the central database")
    if (!url.startsWith("jdbc:postgresql://")) throw ConfigError("CLINIC_DB_URL must start with jdbc:postgresql://")
    val uri = runCatching { URI(url.removePrefix("jdbc:")) }.getOrNull() ?: throw ConfigError("CLINIC_DB_URL is not a valid URL")
    val sslMode = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("sslmode=") }?.substringAfter('=')
    if (uri.host !in LOCAL_DB_HOSTS && sslMode !in TLS_MODES) {
        throw ConfigError("CLINIC_DB_URL points to another host: add sslmode=verify-full (or require / verify-ca) for TLS (R-23)")
    }
    val pool = env["CLINIC_DB_POOL"]?.let { it.trim().toIntOrNull()?.takeIf { n -> n in 1..50 } ?: throw ConfigError("CLINIC_DB_POOL must be 1..50") } ?: 5
    return CentralDb(url, env["CLINIC_DB_USER"], env["CLINIC_DB_PASSWORD"], pool)
}

/**
 * R-22 (F6): the key that signs the access log, from ACCESS_LOG_KEY in [env] (64 hex characters: `openssl rand -hex
 * 32`). Without it: null in [development] (lines stay unkeyed), a [ConfigError] otherwise. It can't be rotated without
 * a new chain version, and losing it leaves the keyed lines unverifiable (R-25).
 */
fun accessLogKey(env: Map<String, String>, development: Boolean): ByteArray? {
    val hex = env["ACCESS_LOG_KEY"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (development) return null else throw ConfigError("ACCESS_LOG_KEY is required: 64 hex characters (openssl rand -hex 32) that sign the access log (R-22)")
    if (!hex.matches(Regex("[0-9a-fA-F]{64}"))) throw ConfigError("ACCESS_LOG_KEY must be 64 hex characters")
    return hex.lowercase().hexToByteArray()
}

/** A pool of [CentralDb.poolSize] connections (5 by default: 1–5 clinics, one instance). */
fun centralDataSource(c: CentralDb): HikariDataSource = HikariDataSource(HikariConfig().apply {
    jdbcUrl = c.url
    username = c.user
    password = c.password
    maximumPoolSize = c.poolSize
    isAutoCommit = false
    transactionIsolation = "TRANSACTION_SERIALIZABLE"
})
