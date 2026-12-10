package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.carryOverAccessLog
import com.luminesway.infinityclinic.audit.terminatedSince
import com.luminesway.infinityclinic.audit.verifyAccessLog
import com.luminesway.infinityclinic.clinics.eraseClinic
import com.luminesway.infinityclinic.patients.reapplyErasures
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDate
import kotlin.system.exitProcess

/** The [OpsChecks] row of the weekly restore test (A07), read by the metrics and alerts (A12). */
const val RESTORE_TEST_CHECK = "backup_restore_test"

/**
 * A07, R-23: whether a backup restored into [restored] is usable: it has patients and its access log verifies (R-22).
 * The result is recorded in [record] (the live database) as [RESTORE_TEST_CHECK] at [now], so an alert fires when the
 * weekly test fails or stops running (A12). [restored] is read as it is, never changed.
 */
internal fun verifyRestore(restored: Database, record: Database, now: Long = System.currentTimeMillis()): Boolean {
    val ok = runCatching { transaction(restored) { Patients.selectAll().count() > 0 } && verifyAccessLog(restored) }.getOrDefault(false)
    recordCheck(record, RESTORE_TEST_CHECK, ok, now)
    return ok
}

/**
 * Makes a restored copy of the central database fit to replace the live one (F2 T5, R-22, R-32, R-33, A09), like
 * [LocalBackups] does on the desktop: erasure requests and clinic terminations of [current] are applied again, the
 * access-log lines the copy lacks are carried over with one RESTORE line by [by], and the copy gets a new epoch
 * ([renewEpoch], C35) so desktops drop their merge base instead of deleting here what the restore took away.
 * [current] null (the live database is lost): only the RESTORE line and the epoch.
 *
 * If [current]'s log doesn't verify, a LOG_BROKEN line names the replaced database, which the operator keeps under
 * that name (`before-restore-<date>`, see docs/operacion/despliegue.md).
 */
internal fun adoptRestore(restored: Database, current: Database?, by: String) {
    if (current == null) {
        carryOverAccessLog(restored, emptyList(), by)
    } else {
        val (erasures, log) = transaction(current) { ErasureRequests.selectAll().toList() to AccessLogTable.selectAll().toList() }
        reapplyErasures(restored, erasures)
        transaction(restored) { terminatedSince(log).forEach(::eraseClinic) }
        carryOverAccessLog(restored, log, by, brokenCopy = "before-restore-${LocalDate.now()}".takeUnless { verifyAccessLog(current) })
    }
    renewEpoch(restored)
}

/**
 * Operator commands of the central server image (A07, F2 T5), run with `docker compose run --rm server <command>`. The
 * live database comes from the environment like the server's; [args] name the restored copy, a database on the same
 * PostgreSQL reached with the same CLINIC_DB_USER and CLINIC_DB_PASSWORD. Exits 0 on success, 1 on failure, 2 on a
 * wrong setting.
 * - `verify-restore <jdbcUrl>`: [verifyRestore], without migrating the copy (it is checked as it was restored).
 * - `adopt-restore <jdbcUrl> <who> [--without-current]`: [adoptRestore], migrating the copy first. It never switches
 *   CLINIC_DB_URL: the operator does, after it succeeds.
 */
internal fun runOperatorCommand(args: List<String>): Nothing {
    val env = System.getenv()
    fun open(url: String, migrate: Boolean) = connectPostgres(centralDataSource(centralDb(env + ("CLINIC_DB_URL" to url), false)!!.copy(poolSize = 1)), migrate = migrate)
    fun live() = connectPostgres(centralDataSource(centralDb(env, false)!!.copy(poolSize = 1)))
    try {
        when (args.firstOrNull()) {
            "verify-restore" -> {
                val url = args.getOrNull(1) ?: usage()
                val ok = verifyRestore(open(url, migrate = false), live())
                println(if (ok) "Restore test passed" else "Restore test FAILED: no patients, or the access log does not verify")
                exitProcess(if (ok) 0 else 1)
            }
            "adopt-restore" -> {
                val url = args.getOrNull(1) ?: usage()
                val by = args.getOrNull(2)?.takeIf { it.isNotBlank() && !it.startsWith("--") } ?: usage()
                val current = if ("--without-current" in args) null else runCatching { live() }.getOrElse {
                    System.err.println("The live database does not answer. Without it, erasures (R-32), terminations (R-33) and log lines after the copy are lost: rerun with --without-current only if it is gone for good.")
                    exitProcess(1)
                }
                adoptRestore(open(url, migrate = true), current, by)
                println("Restored copy adopted: point CLINIC_DB_URL to it and restart the server")
                exitProcess(0)
            }
            else -> usage()
        }
    } catch (e: ConfigError) {
        System.err.println(e.message)
        exitProcess(2)
    }
}

private fun usage(): Nothing {
    System.err.println("Usage: verify-restore <jdbcUrl> | adopt-restore <jdbcUrl> <who> [--without-current]")
    exitProcess(2)
}
