package com.luminesway.infinityclinic.audit

import com.luminesway.infinityclinic.AccessLogHeads
import com.luminesway.infinityclinic.AccessLogTable
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.pdf.PDF_ZONE
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.statements.InsertStatement
import io.micrometer.core.instrument.Metrics
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant

/*
 * R-22: the access log only grows. The one exception is [eraseAccessLogOf], when a clinic's contract ends (R-33);
 * the account purge doesn't touch it. Each clinic has its own chain (A03): a row's hash covers the hash of the
 * clinic's previous row plus its own content, starting from "", and [AccessLogHeads] keeps the clinic's newest hash.
 * Changing or removing any row breaks the chain from there on, which [verifyAccessLog] detects; terminating a clinic
 * erases its chain and touches no other (R-33).
 */

/** [AccessLogTable.hashVersion] of a SHA-256 line chained per clinic (A03). F6 adds 3 (keyed) next to it. */
internal const val PER_CLINIC = 2

/**
 * Appends one line to [clinicId]'s chain. Must run inside the caller's transaction, so the action and its log line
 * commit together. [member] is the team member a MEMBER_ action is about (see [AccessEntry.member]), [change] what it
 * gave them (R-21).
 */
fun logAccess(
    email: String, clinicId: Long, document: String, action: AccessAction,
    at: Long = System.currentTimeMillis(), member: String? = null, change: MemberChange? = null,
) = append(AccessEntry(at, email, clinicId, document, action, member, change))

/** Adds [entry] to the end of its clinic's chain and moves the head; [origin] sets the A04 columns of an imported line. */
private fun append(entry: AccessEntry, origin: (AccessLogTable.(InsertStatement<Number>) -> Unit)? = null) {
    // A03: two first lines of one clinic at once don't collide on the head row; FOR UPDATE then makes the second
    // writer wait for the first (SQLite has one writer anyway).
    AccessLogHeads.insertIgnore { it[clinicId] = entry.clinicId; it[lastHash] = "" }
    val prev = AccessLogHeads.selectAll().where { AccessLogHeads.clinicId eq entry.clinicId }.forUpdate().single()[AccessLogHeads.lastHash]
    val hash = hashOf(prev, entry)
    AccessLogTable.insert {
        it[at] = entry.at
        it[email] = entry.email
        it[clinicId] = entry.clinicId
        it[document] = entry.document
        it[action] = entry.action.name
        it[member] = entry.member
        it[change] = entry.change?.let { c -> Json.encodeToString(c) }
        it[hashVersion] = PER_CLINIC
        it[prevHash] = prev
        it[AccessLogTable.hash] = hash
        origin?.invoke(this, it)
    }
    AccessLogHeads.update({ AccessLogHeads.clinicId eq entry.clinicId }) { it[lastHash] = hash }
}

/**
 * R-22 (A04): appends to [clinicId]'s chain the lines of [nodeId]'s batch it doesn't have yet (same node and origin
 * hash), keeping their author and time, with `received_at` = [now]. Never refuses a batch (losing log lines is worse
 * than keeping them flagged): if the lines don't continue the node's chain of this clinic here, from "" or from the
 * last line taken, it adds a NODE_LOG_BROKEN line. Limit: this server checks the node's chain, not a key (F6), so
 * whoever controls the computer could redo its log before uploading; once uploaded, this server's chain protects it.
 * origin_* and received_at stay out of the hash. Returns the batch's last hash, the node's cursor. Runs in the
 * caller's transaction.
 */
fun importAccessLines(clinicId: Long, nodeId: String, lines: List<AccessLogLine>, now: Long = System.currentTimeMillis()): String? {
    val known = AccessLogTable.selectAll()
        .where { (AccessLogTable.originNode eq nodeId) and (AccessLogTable.originHash inList lines.map { it.hash }) }
        .mapTo(HashSet()) { it[AccessLogTable.originHash] }
    val fresh = lines.filter { it.hash !in known }
    val genesis = AccessLogTable.selectAll()
        .where { (AccessLogTable.originNode eq nodeId) and (AccessLogTable.clinicId eq clinicId) }
        .orderBy(AccessLogTable.id, SortOrder.DESC).limit(1).singleOrNull()?.get(AccessLogTable.originHash).orEmpty()
    val ok = chainIntact(fresh, genesis)
    for (l in fresh) append(l.entry.copy(clinicId = clinicId)) {
        it[originNode] = nodeId; it[originHash] = l.hash; it[originVersion] = l.version; it[receivedAt] = now
    }
    if (!ok) logAccess("system", clinicId, nodeId.replace("-", ""), AccessAction.NODE_LOG_BROKEN, now)
    // A12. ponytail: counted inside the transaction, so a SERIALIZABLE retry (A07) counts twice; move after commit if the numbers matter.
    Metrics.counter("sync_import_lines_total").increment(fresh.size.toDouble())
    if (!ok) Metrics.counter("sync_import_broken_total").increment()
    return lines.lastOrNull()?.hash
}

/** R-22 (A04): up to [limit] lines of [clinicId], oldest first, after the one hashed [after]; from the start if it's gone. */
fun accessLinesAfter(clinicId: Long, after: String?, limit: Int = ACCESS_LOG_BATCH): List<AccessLogLine> {
    val from = after?.let { h ->
        AccessLogTable.selectAll().where { (AccessLogTable.clinicId eq clinicId) and (AccessLogTable.hash eq h) }
            .limit(1).singleOrNull()?.get(AccessLogTable.id)
    } ?: 0L
    return AccessLogTable.selectAll().where { (AccessLogTable.clinicId eq clinicId) and (AccessLogTable.id greater from) }
        .orderBy(AccessLogTable.id).limit(limit).map(::toLine)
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
 * document, action, member), each line of [db] matching one line of [current] only. The hash alone isn't enough when
 * a clinic's chain in [db] took another path than in [current] (a backup from another history): the same line then
 * has another hash and would be appended twice (C28). The hash still counts, so a line tampered with after the backup
 * isn't carried as a new one (the LOG_BROKEN line below records the tamper). Each clinic's log in the backup is
 * normally a prefix of its current one, so the carried lines link to it and get back the very hashes they had (A03: a
 * termination no longer rewrites other clinics' lines); otherwise they are chained again after [db]'s own lines of
 * that clinic, keeping their time. Either way [verifyAccessLog] passes.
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

/**
 * Whether [lines], in stored order, each match their hash and link to the one before, from [genesis] (R-22). Pure,
 * so a clinic's exported `bitacora-cadena.json` (R-33) or a desktop's upload (A04) is checked without a database.
 */
fun chainIntact(lines: List<AccessLogLine>, genesis: String = ""): Boolean {
    var prev = genesis
    return lines.all { l -> (l.prevHash == prev && l.hash == hashOf(prev, l.entry)).also { prev = l.hash } }
}

/**
 * Whether the access log of [clinicId], or of every clinic when null, is intact (R-22, A03): each clinic's lines
 * chain from "" in stored order, and its [AccessLogHeads] row holds its newest line's hash, so removing the newest
 * lines is seen too. A head without lines, or lines without a head, is a break as well.
 */
fun verifyAccessLog(db: Database, clinicId: Long? = null): Boolean = transaction(db) {
    val lines = AccessLogTable.selectAll().let { q -> clinicId?.let { c -> q.where { AccessLogTable.clinicId eq c } } ?: q }
        .orderBy(AccessLogTable.id).map(::toLine).groupBy { it.entry.clinicId }
    val heads = AccessLogHeads.selectAll().let { q -> clinicId?.let { c -> q.where { AccessLogHeads.clinicId eq c } } ?: q }
        .associate { it[AccessLogHeads.clinicId] to it[AccessLogHeads.lastHash] }
    heads.keys == lines.keys && lines.all { (c, chain) -> chainIntact(chain) && heads[c] == chain.last().hash }
}

/**
 * [clinicId]'s log, newest first, with whether its chain is intact.
 * ponytail: verifies and returns every row of the clinic on each call; page it past ~100k rows (F6 Task 3).
 */
fun accessLogOf(db: Database, clinicId: Long): AccessLog = transaction(db) {
    val entries = AccessLogTable.selectAll().where { AccessLogTable.clinicId eq clinicId }
        .orderBy(AccessLogTable.id, SortOrder.DESC).map(::toEntry)
    AccessLog(verifyAccessLog(db, clinicId), entries)
}

/** R-33 (A03): [clinicId]'s chain, oldest first, with its hashes, for the export. Runs in the caller's transaction. */
fun accessChainOf(clinicId: Long): List<AccessLogLine> =
    AccessLogTable.selectAll().where { AccessLogTable.clinicId eq clinicId }.orderBy(AccessLogTable.id).map(::toLine)

private fun toLine(r: ResultRow) =
    AccessLogLine(toEntry(r), r[AccessLogTable.prevHash], r[AccessLogTable.hash], r[AccessLogTable.hashVersion])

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
internal fun hashOf(prev: String, e: AccessEntry): String =
    MessageDigest.getInstance("SHA-256")
        .digest(
            (listOf(prev, e.at, e.email, e.clinicId, e.document, e.action.name) + listOfNotNull(e.member) +
                listOfNotNull(e.change?.run { listOf(role, branch, staffType, oldRole, oldBranch, oldStaffType).joinToString("\u0001") }))
                .joinToString("\u0000").toByteArray(),
        )
        .joinToString("") { "%02x".format(it) }

/**
 * R-33, R-22 (C20, A03): erases [clinicId]'s chain and its head when its contract ends; its lines went to the clinic
 * in its export first. No other clinic's line is touched, so no hash is ever rewritten. Runs in the caller's
 * transaction, which logs the termination right after: that DELETE line starts the clinic's chain again from "".
 */
fun eraseAccessLogOf(clinicId: Long) {
    AccessLogTable.deleteWhere { AccessLogTable.clinicId eq clinicId }
    AccessLogHeads.deleteWhere { AccessLogHeads.clinicId eq clinicId }
}
