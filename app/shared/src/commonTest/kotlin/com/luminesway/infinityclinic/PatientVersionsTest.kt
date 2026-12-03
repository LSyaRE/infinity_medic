package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.PatientVersion
import com.luminesway.infinityclinic.patients.versionChanges
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** R-12: each version shows only what it changed, against the next version of its own kind (R-14). */
class PatientVersionsTest {
    private val now = PatientSummary("Torres", "Ana", "1700000001", LocalDate(1990, 1, 1), phone = "0999", allergies = "Látex", middleName = "María")

    @Test
    fun eachVersionIsComparedWithTheNextOfItsKind() {
        val versions = listOf(
            PatientVersion(2, now.copy(middleName = null, allergies = null), "b@x.com", 3000),
            PatientVersion(1, now.copy(allergies = "Polen"), "b@x.com", 3000, clinical = true),
            PatientVersion(1, now.copy(middleName = null, phone = null, allergies = null), "a@x.com", 1000),
        )
        val changes = versionChanges(versions, now, hideName = false).map { (v, fields) -> v.version to fields.map { Triple(it.field, it.before, it.after) } }
        assertEquals(
            listOf(
                2 to listOf(Triple("middleName", JsonNull, JsonPrimitive("María"))), // allergies isn't identification
                1 to listOf(Triple("allergies", JsonPrimitive("Polen"), JsonPrimitive("Látex"))),
                1 to listOf(Triple("phone", JsonNull, JsonPrimitive("0999"))), // against version 2, not the live patient
            ),
            changes,
        )
        // R-08: a catastrophic patient's name changes stay hidden until the name is revealed.
        assertEquals(emptyList(), versionChanges(versions.take(1), now, hideName = true).single().second)
    }
}
