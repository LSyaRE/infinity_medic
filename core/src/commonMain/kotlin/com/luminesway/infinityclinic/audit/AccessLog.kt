package com.luminesway.infinityclinic.audit

import kotlinx.serialization.Serializable

/** What someone did with a patient's record (R-22). ERASE_CONTACT: a data erasure request (R-32). */
enum class AccessAction { READ, CREATE, UPDATE, DELETE, RESTORE, EXPORT, PRINT, REVEAL_NAME, ERASE_CONTACT }

/**
 * One line of the access log (R-22): who ([email]) did [action] on which patient ([document]) of [clinicId], and
 * when ([at], epoch millis).
 */
@Serializable
data class AccessEntry(val at: Long, val email: String, val clinicId: Long, val document: String, val action: AccessAction)

/** A clinic's access log, newest first. [intact] is false when any stored line was altered or removed (R-22). */
@Serializable
data class AccessLog(val intact: Boolean, val entries: List<AccessEntry>)
