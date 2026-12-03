package com.luminesway.infinityclinic.audit

import com.luminesway.infinityclinic.AccessLogTable
import com.luminesway.infinityclinic.Clinics
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.security.MessageDigest

/*
 * R-22: the access log only grows. There is deliberately no update or delete here, and the account purge doesn't
 * touch it. Each row's hash covers the previous row's hash plus its own content, so changing or removing any row
 * breaks the chain from there on, which [verifyAccessLog] detects.
 */

/**
 * Appends one line. Must run inside the caller's transaction, so the action and its log line commit together.
 * [member] is the team member a MEMBER_ action is about (see [AccessEntry.member]).
 */
fun logAccess(
    email: String, clinicId: Long, document: String, action: AccessAction,
    at: Long = System.currentTimeMillis(), member: String? = null,
) {
    val prev = AccessLogTable.selectAll().orderBy(AccessLogTable.id, SortOrder.DESC).limit(1).singleOrNull()
        ?.get(AccessLogTable.hash).orEmpty()
    val entry = AccessEntry(at, email, clinicId, document, action, member)
    AccessLogTable.insert {
        it[AccessLogTable.at] = at
        it[AccessLogTable.email] = email
        it[AccessLogTable.clinicId] = clinicId
        it[AccessLogTable.document] = document
        it[AccessLogTable.action] = action.name
        it[AccessLogTable.member] = member
        it[prevHash] = prev
        it[hash] = hashOf(prev, entry)
    }
}

/**
 * R-22, R-23: after a backup is restored into [db], appends the lines of [current] (rows of [AccessLogTable] read from
 * the database being replaced) that [db] lacks, then one [AccessAction.RESTORE] line by [by] per clinic, with an
 * empty document like other clinic-wide lines. So a restore neither drops log lines written after the backup (the
 * READs, UPDATEs, the ERASE_CONTACT of a request [com.luminesway.infinityclinic.patients.reapplyErasures] answers
 * again) nor goes unseen.
 *
 * A line counts as present when its hash is in [db]. The backup's log is normally a prefix of the current one, so the
 * carried lines link to it and get back the very hashes they had; otherwise (a backup from another history) they are
 * chained again after [db]'s own lines, keeping their time. Either way [verifyAccessLog] passes.
 *
 * A [current] log that was already tampered with would come out re-chained clean, so the caller passes [brokenCopy]
 * (what tells apart the copy that keeps the database it replaced; it must fit [AccessLogTable.document]) when
 * [verifyAccessLog] failed on it: each clinic then gets an [AccessAction.LOG_BROKEN] line with it as document, just
 * before its RESTORE line, and the tamper stays on record (R-22).
 */
fun carryOverAccessLog(
    db: Database, current: List<ResultRow>, by: String, brokenCopy: String? = null, at: Long = System.currentTimeMillis(),
) = transaction(db) {
    val known = AccessLogTable.selectAll().map { it[AccessLogTable.hash] }.toSet()
    val carried = current.sortedBy { it[AccessLogTable.id] }.filter { it[AccessLogTable.hash] !in known }.map(::toEntry)
    for (e in carried) logAccess(e.email, e.clinicId, e.document, e.action, e.at, e.member)
    // Clinics of the restored copy plus those only the replaced database had, whose data the restore took away.
    val clinics = (Clinics.selectAll().map { it[Clinics.id] } + carried.map { it.clinicId }).distinct()
    for (clinicId in clinics) {
        if (brokenCopy != null) logAccess(by, clinicId, brokenCopy, AccessAction.LOG_BROKEN, at)
        logAccess(by, clinicId, "", AccessAction.RESTORE, at)
    }
}

/** Whether every row still matches its hash and links to the one before it (R-22). */
fun verifyAccessLog(db: Database): Boolean = transaction(db) {
    var prev = ""
    AccessLogTable.selectAll().orderBy(AccessLogTable.id, SortOrder.ASC).all { r ->
        val ok = r[AccessLogTable.prevHash] == prev && r[AccessLogTable.hash] == hashOf(prev, toEntry(r))
        prev = r[AccessLogTable.hash]
        ok
    }
}

/**
 * [clinicId]'s log, newest first, with whether the whole chain is intact.
 * ponytail: verifies and returns every row on each call; page it and checkpoint the verification past ~100k rows.
 */
fun accessLogOf(db: Database, clinicId: Long): AccessLog = transaction(db) {
    val entries = AccessLogTable.selectAll().where { AccessLogTable.clinicId eq clinicId }
        .orderBy(AccessLogTable.id, SortOrder.DESC).map(::toEntry)
    AccessLog(verifyAccessLog(db), entries)
}

private fun toEntry(r: ResultRow) = AccessEntry(
    at = r[AccessLogTable.at],
    email = r[AccessLogTable.email],
    clinicId = r[AccessLogTable.clinicId],
    document = r[AccessLogTable.document],
    action = AccessAction.valueOf(r[AccessLogTable.action]),
    member = r[AccessLogTable.member],
)

// Fields joined with a separator that can't appear in them, so two different rows never hash the same text.
// [AccessEntry.member] is added only when set: lines stored before it existed keep the hash they were stored with.
private fun hashOf(prev: String, e: AccessEntry): String =
    MessageDigest.getInstance("SHA-256")
        .digest(
            (listOf(prev, e.at, e.email, e.clinicId, e.document, e.action.name) + listOfNotNull(e.member))
                .joinToString("\u0000").toByteArray(),
        )
        .joinToString("") { "%02x".format(it) }
