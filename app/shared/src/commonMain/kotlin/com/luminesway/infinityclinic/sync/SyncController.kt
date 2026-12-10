package com.luminesway.infinityclinic.sync

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.luminesway.infinityclinic.APP_VERSION
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.getPlatform
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * Sync of the signed-in account with the server set in Settings › Server, for the desktop app. Holds the remote
 * session (in memory only: the password is asked once per sign-in) and the state saved next to the local database.
 */
@Stable
class SyncController(
    private val storage: SyncStorage,
    val remoteUrl: String,
    val email: String,
    private val localToken: String,
    private val localUrl: () -> String = { currentServerUrl },
) {
    private val lock = Mutex()
    // Before [state]: load() reads them. The account's base and conflicts; the id maps, the node id and the access-log
    // cursors go in the server's file, shared by every account of this computer, so members can sync clinics their
    // administrator mapped and the computer's log is one upload whoever administers it (A04).
    private val fileName = "sync-" + "$remoteUrl-$email".replace(Regex("[^A-Za-z0-9]"), "_") + ".json"
    private val idsFile = "sync-" + remoteUrl.replace(Regex("[^A-Za-z0-9]"), "_") + ".json"

    var remoteToken by mutableStateOf<String?>(null)
        private set
    var running by mutableStateOf(false)
        private set
    /** (done, total) while running. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var error by mutableStateOf<SyncError?>(null)
        private set
    var state by mutableStateOf(load())
        private set
    /**
     * The central server didn't answer the last attempt: the app keeps working on this computer's database and the
     * header says so (R-26, see docs/operacion/contingencia.md).
     */
    val offline: Boolean get() = error == SyncError.NETWORK

    /** Older account files still hold their id maps: they join the server's file on the next save. */
    private fun load(): SyncState {
        fun read(name: String) = storage.read(name)?.let { runCatching { json.decodeFromString<SyncState>(it) }.getOrNull() } ?: SyncState()
        val account = read(fileName)
        val ids = read(idsFile)
        return account.copy(
            clinics = account.clinics + ids.clinics, branches = account.branches + ids.branches, mapEpochs = ids.mapEpochs,
            nodeId = ids.nodeId, logCursors = ids.logCursors,
        )
    }

    // The computer's id (A12, A04) goes with the id maps: it is the computer's, not the account's.
    private fun save() {
        storage.write(idsFile, json.encodeToString(SyncState(
            clinics = state.clinics, branches = state.branches, mapEpochs = state.mapEpochs,
            nodeId = state.nodeId, logCursors = state.logCursors,
        )))
        storage.write(fileName, json.encodeToString(state.copy(
            clinics = emptyMap(), branches = emptyMap(), mapEpochs = emptyMap(), nodeId = "", logCursors = emptyMap(),
        )))
    }

    /**
     * Signs in to the server; false (with [error] set) if it failed. [code]: the second factor's, once the server
     * asked for it ([SyncError.MFA_CODE_NEEDED], F4).
     */
    suspend fun connect(password: String, code: String? = null): Boolean = try {
        remoteToken = connectRemote(remoteUrl, email, password, code)
        error = null
        true
    } catch (e: SyncFailure) {
        error = e.error
        false
    }

    /** One sync pass. Returns the open conflicts afterwards. Does nothing until [connect] has worked. */
    suspend fun sync(): Int = withEngine { engine ->
        engine.run { done, total -> progress = done to total }
    }

    suspend fun resolve(conflict: SyncConflict, keepLocal: Map<String, Boolean>) {
        withEngine { it.resolve(conflict, keepLocal) }
    }

    private suspend fun withEngine(block: suspend (SyncEngine) -> Unit): Int = lock.withLock {
        val token = remoteToken ?: return state.conflicts.size
        running = true
        state = load() // another account may have mapped clinics since
        val lastError = error
        val engine = SyncEngine(remoteUrl, localToken, token, state, localUrl) { clinicId, s -> nodeTelemetry(clinicId, s, lastError) }
        try {
            block(engine)
            error = null
        } catch (e: SyncFailure) {
            error = e.error
            if (e.error == SyncError.REMOTE_SESSION) remoteToken = null
        } finally {
            // Saved also after a failure: what was uploaded stays uploaded.
            state = engine.state
            save()
            running = false
            progress = null
        }
        state.conflicts.size
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * A12 (R-25, R-26): what this computer reports for its local clinic [clinicId] after a sync: [state]'s node id, last
 * good sync and open conflicts, [lastError] (the previous pass's, if it failed), the last good local backup and
 * whether the local access log verified on its last hourly check. No patient data (R-46).
 */
internal fun nodeTelemetry(clinicId: Long, state: SyncState, lastError: SyncError?): NodeTelemetry {
    val platform = getPlatform()
    return NodeTelemetry(
        nodeId = state.nodeId, appVersion = APP_VERSION, lastSyncOkAt = state.lastSync, lastSyncError = lastError,
        openConflicts = state.conflicts.size, backupLastOkAt = platform.backups?.last()?.takeIf { it.ok }?.at,
        localLogIntact = platform.localLogIntact(clinicId),
    )
}

/** The sync of this session, or null where there is none (not desktop, or no server set). */
val LocalSync = staticCompositionLocalOf<SyncController?> { null }
