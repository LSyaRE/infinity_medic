package com.luminesway.infinityclinic.backup

/**
 * R-23 (encrypted and tested backups): the copies of the desktop database kept on this computer. Implemented by the
 * server that runs inside the desktop app; the app only sees this, through `Platform.backups`.
 *
 * Every call reads or writes files and may take seconds: call it off the main thread.
 */
interface Backups {
    /** Outcome of the latest backup attempt, or null if none was made yet. */
    fun last(): BackupStatus?

    /** The backups that can be restored, newest first, by file name. */
    fun names(): List<String>

    /** Backs up now, checks that the copy restores, and drops copies beyond the newest 30. Never throws. */
    fun backUp(): BackupStatus

    /** [backUp] if there is no good backup from today; null if there is one. For the daily backup on start. */
    fun backUpIfDue(): BackupStatus?

    /**
     * Restores the backup [name] the next time the app starts, when the database is closed. The current database is
     * kept first as another backup, so a restore can be undone. [by] is the e-mail of who asks for it: the access log
     * names them on the restore line (R-22).
     */
    fun restoreOnNextStart(name: String, by: String)
}

/** One backup attempt, made at [at] (epoch millis): [file] when it was written and verified, else [error] says why not. */
data class BackupStatus(val at: Long, val file: String?, val error: String?) {
    val ok: Boolean get() = file != null
}
