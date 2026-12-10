package com.luminesway.infinityclinic.patients

import kotlinx.serialization.Serializable

/**
 * R-12: one replaced version of a patient, as `GET /clinics/{id}/patients/{document}/versions` lists them, newest first.
 * [replacedBy] (R-11) is who replaced it, at [replacedAt] (epoch millis). A10: [viaSync] when a sync brought that
 * edit from another server, with who made it and when there; [receivedAt] is when it arrived here.
 *
 * R-14: identification and clinical data are versioned apart, each with its own [version] count. A [clinical] entry
 * only carries the old clinical fields; the rest of its [data] is the live patient's. Staff who don't see clinical
 * data (R-21) get no clinical entries.
 */
@Serializable
data class PatientVersion(
    val version: Int,
    val data: PatientSummary,
    val replacedBy: String,
    val replacedAt: Long,
    val clinical: Boolean = false,
    val viaSync: Boolean = false,
    val receivedAt: Long? = null,
)
