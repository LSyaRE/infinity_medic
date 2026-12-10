package com.luminesway.infinityclinic.audit

import com.luminesway.infinityclinic.AccessLogTable
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.pdf.PDF_ZONE
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant

/*
 * R-22: the access log only grows. The one exception is [eraseAccessLogOf], when a clinic's contract ends (R-33);
 * the account purge doesn't touch it. Each row's hash covers the previous row's hash plus its own content, so changing or removing any row
 * breaks the chain from there on, which [verifyAccessLog] detects.
 */

/**
 * Appends one line. Must run inside the caller's transaction, so the action and its log line commit together.
 * [member] is the team member a MEMBER_ action is about (see [AccessEntry.member]), [change] what it gave them (R-21).
 */
fun logAccess(
    email: String, clinicId: Long, document: String, action: AccessAction,
    at: Long = System.currentTimeMillis(), member: String? = null, change: MemberChange? = null,
) {
    val prev = AccessLogTable.selectAll().orderBy(AccessLogTable.id, SortOrder.DESC).limit(1).singleOrNull()
        ?.get(AccessLogTable.hash).orEmpty()
    val entry = AccessEntry(at, email, clinicId, document, action, member, change)
    AccessLogTable.insert {
        it[AccessLogTable.at] = at
        it[AccessLogTable.email] = email
        it[AccessLogTable.clinicId] = clinicId
        it[AccessLogTable.document] = document
        it[AccessLogTable.action] = action.name
        it[AccessLogTable.member] = member
        it[AccessLogTable.change] = change?.let { c -> Json.encodeToString(c) }
        it[prevHash] = prev
        it[hash] = hashOf(prev, entry)
    }
}

/**
 * R-22 (A02): what a desktop sync listing leaves: one SYNC_PULL by [email] for [document] of [clinicId] per day
 * (Ecuador mainland time, [PDF_ZONE]; in Galápagos the day starts at 01:00, at most one line more). Without it
 * every 5-minute pass would log every patient's records as opened. Runs in the caller's transaction.
 * Two passes at the same instant may both log one; harmless.
 */
fun logSyncPull(email: String, clinicId: Long, document: String, at: Long = System.currentTimeMillis()) {
    val day = Instant.ofEpochMilli(at).atZone(PDF_ZONE).toLocalDate()
    val from = day.atStartOfDay(PDF_ZONE).toInstant().toEpochMilli()
    val to = day.plusDays(1).atStartOfDay(PDF_ZONE).toInstant().toEpochMilli()
    val logged = AccessLogTable.selectAll().where {
        (AccessLogTable.clinicId eq clinicId) and (AccessLogTable.document eq document) and
            (AccessLogTable.at greaterEq from) and (AccessLogTable.at less to) and
            (AccessLogTable.action eq AccessAction.SYNC_PULL.name) and (AccessLogTable.email eq email)
    }.limit(1).any()
    if (!logged) logAccess(email, clinicId, document, AccessAction.SYNC_PULL, at)
}

/** A read of [document]'s records by [by]: a [logSyncPull] if the sync asked ([syncPull]), else a READ (R-22). */
fun logRead(by: String, clinicId: Long, document: String, syncPull: Boolean) =
    if (syncPull) logSyncPull(by, clinicId, document) else logAccess(by, clinicId, document, AccessAction.READ)

/**
 * R-22, R-23: after a backup is restored into [db], appends the lines of [current] (rows of [AccessLogTable] read from
 * the database being replaced) that [db] lacks, then one [AccessAction.RESTORE] line by [by] per clinic, with an
 * empty document like other clinic-wide lines. So a restore neither drops log lines written after the backup (the
 * READs, UPDATEs, the ERASE_CONTACT of a request [com.luminesway.infinityclinic.patients.reapplyErasures] answers
 * again) nor goes unseen.
 *
 * A line counts as present when its hash is in [db], or a line of [db] has the same content (time, who, clinic,
 * document, action, member), each line of [db] matching one line of [current] only. The hash alone isn't enough: a
 * termination after the backup relinks every later line (see [eraseAccessLogOf]), so their hashes no longer match the
 * backup's and they would be appended twice (C28); the content is what a relink keeps. The hash still counts, so a
 * line tampered with after the backup isn't carried as a new one (the LOG_BROKEN line below records the tamper).
 * The backup's log is normally a prefix of the current one, so the carried lines link to it and get back the very
 * hashes they had; otherwise (a backup from another history, or one relinked since) they are chained again after
 * [db]'s own lines, keeping their time. Either way [verifyAccessLog] passes.
 *
 * A [current] log that was already tampered with would come out re-chained clean, so the caller passes [brokenCopy]
 * (what tells apart the copy that keeps the database it replaced; it must fit [AccessLogTable.document]) when
 * [verifyAccessLog] failed on it: each clinic then gets an [AccessAction.LOG_BROKEN] line with it as document, just
 * before its RESTORE line, and the tamper stays on record (R-22).
 */
fun carryOverAccessLog(
    db: Database, current: List<ResultRow>, by: String, brokenCopy: String? = null, at: Long = System.currentTimeMillis(),
) = transaction(db) {
    val restored = AccessLogTable.selectAll().toList()
    val hashes = restored.map { it[AccessLogTable.hash] }.toSet()
    val contents = restored.groupingBy(::toEntry).eachCount().toMutableMap()
    val carried = current.sortedBy { it[AccessLogTable.id] }.filter { r ->
        val entry = toEntry(r)
        val left = contents[entry] ?: 0
        if (left > 0) contents[entry] = left - 1
        left == 0 && r[AccessLogTable.hash] !in hashes
    }.map(::toEntry)
    for (e in carried) logAccess(e.email, e.clinicId, e.document, e.action, e.at, e.member, e.change)
    // Clinics of the restored copy plus those only the replaced database had, whose data the restore took away;
    // not one terminated since (R-33): its DELETE line is all that may stay of it.
    val clinics = (Clinics.selectAll().map { it[Clinics.id] } + carried.map { it.clinicId }).distinct() -
        carried.filter { it.endsClinic }.map { it.clinicId }.toSet()
    for (clinicId in clinics) {
        if (brokenCopy != null) logAccess(by, clinicId, brokenCopy, AccessAction.LOG_BROKEN, at)
        logAccess(by, clinicId, "", AccessAction.RESTORE, at)
    }
}

/**
 * R-33 (C28): the clinics [current] (rows of [AccessLogTable] from the database a restore replaces) logs as terminated
 * whose termination line the log of the caller's transaction lacks: they ended after the backup was taken, so the
 * restore erases them again. Runs in the caller's transaction.
 */
fun terminatedSince(current: List<ResultRow>): List<Long> {
    val known = AccessLogTable.selectAll().map(::toEntry).toSet()
    return current.map(::toEntry).filter { it.endsClinic && it !in known }.map { it.clinicId }.distinct()
}

/** The line [com.luminesway.infinityclinic.clinics.ExportService.terminate] logs last: a clinic-wide DELETE (R-33). */
private val AccessEntry.endsClinic get() = action == AccessAction.DELETE && document.isEmpty()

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
    change = r[AccessLogTable.change]?.let { Json.decodeFromString<MemberChange>(it) },
)

// Fields joined with a separator that can't appear in them, so two different rows never hash the same text.
// [AccessEntry.member] and [AccessEntry.change] are added only when set: lines stored before they existed keep the
// hash they were stored with (R-22). The change is hashed field by field, not as its JSON, so the JSON format can't
// break the chain.
private fun hashOf(prev: String, e: AccessEntry): String =
    MessageDigest.getInstance("SHA-256")
        .digest(
            (listOf(prev, e.at, e.email, e.clinicId, e.document, e.action.name) + listOfNotNull(e.member) +
                listOfNotNull(e.change?.run { listOf(role, branch, staffType, oldRole, oldBranch, oldStaffType).joinToString("\u0001") }))
                .joinToString("\u0000").toByteArray(),
        )
        .joinToString("") { "%02x".format(it) }

/**
 * R-33, R-22 (C20): erases [clinicId]'s lines when its contract ends; they went to the clinic in its export first.
 * Runs in the caller's transaction, which logs the termination right after: that line marks where the chain was relinked.
 *
 * The chain runs across clinics, so every line after the first erased one is linked again to the line kept before
 * it, with the same content and order, and [verifyAccessLog] still passes for the other clinics. Only lines that
 * verified are relinked: one already broken (tampered with) is left as it was, so erasing never hides it.
 * ponytail: rewrites every later line in one transaction; fine for the thousands, batch it past ~100k lines.
 */
fun eraseAccessLogOf(clinicId: Long) {
    val rows = AccessLogTable.selectAll().orderBy(AccessLogTable.id, SortOrder.ASC).toList()
    AccessLogTable.deleteWhere { AccessLogTable.clinicId eq clinicId }
    var stored = "" // the stored hash of the line before, erased or not
    var kept = "" // the hash, after relinking, of the last line kept
    for (r in rows) {
        val hash = r[AccessLogTable.hash]
        if (r[AccessLogTable.clinicId] != clinicId) {
            val entry = toEntry(r)
            val valid = r[AccessLogTable.prevHash] == stored && hash == hashOf(stored, entry)
            val relinked = if (valid) hashOf(kept, entry) else hash
            if (relinked != hash) {
                AccessLogTable.update({ AccessLogTable.id eq r[AccessLogTable.id] }) {
                    it[prevHash] = kept
                    it[AccessLogTable.hash] = relinked
                }
            }
            kept = relinked
        }
        stored = hash
    }
}
