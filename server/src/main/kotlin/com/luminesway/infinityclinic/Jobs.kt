package com.luminesway.infinityclinic

import io.ktor.server.application.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.time.Duration

/**
 * A07: runs [body] unless another central instance is running the job [name] right now (a Postgres advisory lock,
 * held for the transaction, so a pool can't leave it on a stray connection; [body]'s own `transaction(db)` calls join
 * it). SQLite (the desktop, one process) always runs it. Returns whether it ran.
 * Jobs must be idempotent: two instances can still run one after the other.
 */
internal fun runExclusive(db: Database, name: String, body: () -> Unit): Boolean =
    if (db.dialect !is PostgreSQLDialect) {
        body()
        true
    } else {
        transaction(db) {
            val got = exec("SELECT pg_try_advisory_xact_lock(${name.hashCode()})") { it.next() && it.getBoolean(1) } == true
            if (got) body()
            got
        }
    }

/**
 * A07: runs [body] now and then every [every], on one central instance at a time ([runExclusive]). A failure is logged
 * redacted (A01, R-23) and the job runs again next time, instead of the loop dying silently. Stops with the application.
 */
fun Application.scheduleJob(db: Database, name: String, every: Duration, body: () -> Unit) {
    launch(Dispatchers.IO) {
        while (isActive) {
            runCatching { runExclusive(db, name, body) }.onFailure { log.error("Job {} failed", name, it.redacted()) }
            delay(every)
        }
    }
}
