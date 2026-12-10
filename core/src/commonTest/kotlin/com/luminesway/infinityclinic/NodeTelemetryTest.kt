package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.sync.NodeTelemetry
import com.luminesway.infinityclinic.sync.SyncError
import com.luminesway.infinityclinic.sync.TelemetryError
import com.luminesway.infinityclinic.sync.validate
import kotlin.test.Test
import kotlin.test.assertEquals

/** A12, R-46: what a desktop reports is checked before it is stored: ids, versions and counts only. */
class NodeTelemetryTest {
    private val ok = NodeTelemetry(
        nodeId = "3f0c2a52-7d3e-4c1b-9a51-2b6f1c0e9d11", appVersion = "1.0.0",
        lastSyncOkAt = 1, lastSyncError = SyncError.NETWORK, openConflicts = 0, backupLastOkAt = null, localLogIntact = true,
    )

    @Test
    fun aValidReportHasNoErrors() = assertEquals(emptySet(), ok.validate())

    @Test
    fun theNodeIdMustBeAUuid() = assertEquals(setOf(TelemetryError.NODE_ID), ok.copy(nodeId = "Torres").validate())

    @Test
    fun theVersionMustBeNumeric() = assertEquals(setOf(TelemetryError.APP_VERSION), ok.copy(appVersion = "1.0 beta").validate())

    @Test
    fun countsCantBeNegative() = assertEquals(setOf(TelemetryError.COUNT), ok.copy(openConflicts = -1).validate())
}
