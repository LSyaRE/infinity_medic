package com.luminesway.infinityclinic

import io.ktor.server.plugins.BadRequestException
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.selectAll

/** A08: a 400 unless every uid a client sent is one [isValidUid] accepts. */
internal fun requireValidUids(vararg uids: String?) {
    if (uids.any { it != null && !isValidUid(it) }) throw BadRequestException("Invalid uid")
}

/** A08: what a create carrying a uid finds already stored under it. */
internal sealed interface UidMatch {
    /** Nothing: insert it. */
    data object None : UidMatch
    /** The same record, sent again (a retry, a double click, a second sync): answer it, store nothing (R-12, R-22). */
    data class Same(val id: Long) : UidMatch
    /** Someone else's, or another patient's: a 409 that says nothing about it. */
    data object Taken : UidMatch
}

/**
 * A08: [uid] looked up in a clinical record table by its columns. [UidMatch.Same] only when the stored row is
 * [by]'s record of the same patient ([clinicId], one of its [documents], A16). Runs in the caller's transaction.
 */
internal fun uidMatch(
    uid: String?, uidColumn: Column<String>, idColumn: Column<Long>,
    clinicColumn: Column<Long>, documentColumn: Column<String>, authorColumn: Column<String>,
    clinicId: Long, documents: List<String>, by: String,
): UidMatch {
    val row = uid?.let { uidColumn.table.selectAll().where { uidColumn eq it }.singleOrNull() } ?: return UidMatch.None
    val same = row[clinicColumn] == clinicId && row[documentColumn] in documents && row[authorColumn] == by
    return if (same) UidMatch.Same(row[idColumn]) else UidMatch.Taken
}

/**
 * A08: runs [create] again once if a concurrent create with the same uid won the race to the unique index (Postgres
 * runs READ COMMITTED; SQLite's serializable transactions never get here), so the second run finds it and answers it.
 */
internal fun <T> retryingUidRace(create: () -> T): T = try {
    create()
} catch (e: ExposedSQLException) {
    if (e.sqlState != "23505") throw e
    create()
}
