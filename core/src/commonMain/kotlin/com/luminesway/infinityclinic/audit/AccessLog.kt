package com.luminesway.infinityclinic.audit

import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.StaffType
import kotlinx.serialization.Serializable

/**
 * What someone did with a patient's record (R-22). ERASE_CONTACT: a data erasure request (R-32).
 * The MEMBER_ ones are team changes (adding, editing or removing someone, see [AccessEntry.member]): R-22 asks only
 * for access to records, but a role or staff type decides who sees them (R-21), so they go in the same chained log.
 * LOG_BROKEN: a restore found the log it replaced already altered; [AccessEntry.document] tells which copy of that
 * database was kept as evidence (`before-restore-<document>.db.enc` on desktop) (R-22).
 * SYNC_PULL: the desktop sync listed this patient's records (at most one per account, clinic, patient and day, A02);
 * with an empty document, the whole patient list (F1).
 */
enum class AccessAction {
    READ, CREATE, UPDATE, DELETE, RESTORE, EXPORT, PRINT, REVEAL_NAME, ERASE_CONTACT, MEMBER_ADD, MEMBER_UPDATE, MEMBER_REMOVE,
    LOG_BROKEN, SYNC_PULL,
    /** F1 T5 (R-22): opened the patient list; [AccessEntry.document] is empty. One line per call. */
    LIST,
    /** A16 (R-02, R-22): the patient's document was corrected; [AccessEntry.document] is the one it had before. */
    DOCUMENT_CHANGED,
    /** A04 (R-22): a desktop's uploaded log didn't verify; [AccessEntry.document] is its node id without dashes. */
    NODE_LOG_BROKEN,
    /** F8 (R-22): booked, rescheduled or changed the status of one of this patient's appointments. */
    SCHEDULE,
}

/**
 * Whether a line with this action changed data the clinic export holds (R-33, C37): only these make an export
 * stale for termination. Reads, prints, exports and sync listings don't; they reach the clinic in the termination's
 * log tail. A `when` on purpose: a new action must decide.
 */
val AccessAction.changesData: Boolean get() = when (this) {
    AccessAction.CREATE, AccessAction.UPDATE, AccessAction.DELETE, AccessAction.RESTORE, AccessAction.ERASE_CONTACT,
    AccessAction.MEMBER_ADD, AccessAction.MEMBER_UPDATE, AccessAction.MEMBER_REMOVE, AccessAction.LOG_BROKEN,
    AccessAction.DOCUMENT_CHANGED -> true
    AccessAction.NODE_LOG_BROKEN, AccessAction.SCHEDULE -> true
    AccessAction.READ, AccessAction.EXPORT, AccessAction.PRINT, AccessAction.REVEAL_NAME, AccessAction.SYNC_PULL,
    AccessAction.LIST -> false
}

/**
 * One line of the access log (R-22): who ([email]) did [action] on which patient ([document]) of [clinicId], and
 * when ([at], epoch millis). [document] is empty for clinic-wide lines (a whole export, the clinic's termination) and
 * team changes; for these [member] is the e-mail of the team member who was added, edited or removed, and [change]
 * what they were given (R-21).
 */
@Serializable
data class AccessEntry(
    val at: Long,
    val email: String,
    val clinicId: Long,
    val document: String,
    val action: AccessAction,
    val member: String? = null,
    val change: MemberChange? = null,
    /**
     * A16 (R-02): the patient's document now, when [document] was corrected since this line; filled in by the server
     * when it lists the log, never stored nor hashed.
     */
    val currentDocument: String? = null,
)

/**
 * R-21, R-22: what a MEMBER_ADD or MEMBER_UPDATE line gave the member, so the log shows who could see what and since
 * when. A null field didn't change. MEMBER_ADD sets the three new values; MEMBER_UPDATE only the fields that changed,
 * each with its old value (`old…`). [branch] is the branch's name at that moment. No patient data goes in it.
 */
@Serializable
data class MemberChange(
    val role: Role? = null,
    val branch: String? = null,
    val staffType: StaffType? = null,
    val oldRole: Role? = null,
    val oldBranch: String? = null,
    val oldStaffType: StaffType? = null,
)

/**
 * One stored access-log line with its chain fields, as the clinic export carries it (R-33) and as a desktop uploads
 * it (A04). [hash] covers [prevHash] and [entry]; [version] is how: 2 = SHA-256, one chain per clinic (A03).
 */
@Serializable
data class AccessLogLine(val entry: AccessEntry, val prevHash: String, val hash: String, val version: Int)

/**
 * R-22 (F6): one checkpoint of a clinic's access-log chain, kept outside the database (the server's
 * `AccessLogAnchor`): its newest line ([lastId], [hash]; 0 and "" when it had none) at [at], whether the chain
 * verified ([intact]), and [mac], the HMAC-SHA256 of all that with the clinic's key, empty without a key. Exported with
 * the clinic's data (R-33, `bitacora-anclas.json`).
 */
@Serializable
data class Checkpoint(val clinicId: Long, val lastId: Long, val hash: String, val at: Long, val intact: Boolean, val mac: String = "")

/** R-22 (A04): a batch of a desktop's access-log lines of one clinic, oldest first, sent by its administrator. */
@Serializable
data class AccessLogImport(val nodeId: String, val lines: List<AccessLogLine>)

/** The hash of the batch's last line, which the desktop keeps as its cursor; null for an empty batch. */
@Serializable
data class AccessLogImported(val lastHash: String?)

/** Most lines one [AccessLogImport] may carry. */
const val ACCESS_LOG_BATCH = 1000

/** Lines of one [AccessLog] page when the caller doesn't ask for a number (F6). */
const val ACCESS_LOG_PAGE = 200

/**
 * A page of a clinic's access log, newest first. [intact] is false when any stored line was altered or removed (R-22).
 * [nextBefore] is what to ask for as `before` to get the next, older page; null when there is none (F6). Entries carry
 * no id on purpose: restores and sync compare them by content (C28, A04).
 */
@Serializable
data class AccessLog(val intact: Boolean, val entries: List<AccessEntry>, val nextBefore: Long? = null)
