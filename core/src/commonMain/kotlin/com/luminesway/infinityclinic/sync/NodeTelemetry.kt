package com.luminesway.infinityclinic.sync

import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * What a desktop reports to the central server after each sync (A12, R-25, R-26), so it learns that a branch stopped
 * syncing, backing up or has a broken local access log. Counts, times and codes only: no patient, name or free text
 * (R-46). [nodeId] is the computer's id (a UUID), never a person's.
 */
@Serializable
data class NodeTelemetry(
    val nodeId: String,
    val appVersion: String,
    val lastSyncOkAt: Long?,
    val lastSyncError: SyncError?,
    val openConflicts: Int,
    val backupLastOkAt: Long?,
    val localLogIntact: Boolean?,
)

enum class TelemetryError { NODE_ID, APP_VERSION, COUNT }

private val VERSION = Regex("""\d{1,3}\.\d{1,3}\.\d{1,3}""")

/** What is wrong with this report; empty if it can be stored (A12). */
@OptIn(ExperimentalUuidApi::class)
fun NodeTelemetry.validate(): Set<TelemetryError> = buildSet {
    if (runCatching { Uuid.parse(nodeId) }.isFailure) add(TelemetryError.NODE_ID)
    if (!VERSION.matches(appVersion)) add(TelemetryError.APP_VERSION)
    if (openConflicts < 0) add(TelemetryError.COUNT)
}
