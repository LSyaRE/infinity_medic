package com.luminesway.infinityclinic.incidents

import kotlinx.serialization.Serializable

/**
 * R-25: a data breach notice from Infinity Clinic (the processor) to the clinics it affects (the controllers), due
 * within 2 days. The operator sends it with [affectedClinicIds] to `POST /admin/incidents`; an affected clinic's
 * administrator gets it back, without that list, until they acknowledge it. R-46: it goes to clinics, never to patients.
 */
@Serializable
data class Incident(
    val id: Long = 0,
    val createdAt: Long = 0,
    val title: String,
    val body: String,
    val affectedClinicIds: List<Long> = emptyList(),
)
