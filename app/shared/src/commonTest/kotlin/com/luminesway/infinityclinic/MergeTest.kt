package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.sync.PATIENT_FIELDS
import com.luminesway.infinityclinic.sync.merge3
import com.luminesway.infinityclinic.sync.resolve
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class MergeTest {
    private fun rec(vararg pairs: Pair<String, String?>) = JsonObject(pairs.associate { (k, v) -> k to JsonPrimitive(v) })
    private val fields = listOf("a", "b", "c")

    @Test
    fun oneSidedChangesMergeAndBothSidedOnesConflict() {
        val base = rec("a" to "1", "b" to "1", "c" to "1")
        val result = merge3(base, rec("a" to "local", "b" to "1", "c" to "x"), rec("a" to "1", "b" to "remote", "c" to "y"), fields)
        assertEquals(rec("a" to "local", "b" to "remote", "c" to "x"), result.merged)
        assertEquals(listOf("c"), result.conflicts.map { it.field })
        assertEquals("y", (resolve(result.merged, result.conflicts, mapOf("c" to false))["c"] as JsonPrimitive).content)
    }

    @Test
    fun withoutBaseValuesFillEmptiesAndDifferencesConflict() {
        val result = merge3(null, rec("a" to "ana", "b" to null, "c" to "x"), rec("a" to null, "b" to "099", "c" to "y"), fields)
        assertEquals(rec("a" to "ana", "b" to "099", "c" to "x"), result.merged)
        assertEquals(listOf("c"), result.conflicts.map { it.field })
    }

    /** H17: one side recorded allergies, the other marked «none known»: both merge on their own, then allergies win. */
    @Test
    fun recordedAllergiesWinOverNoneKnownInAMerge() {
        val json = Json { encodeDefaults = true }
        fun enc(p: PatientSummary) = json.encodeToJsonElement(PatientSummary.serializer(), p).jsonObject
        val ana = PatientSummary("Torres", "Ana", "1700000001", LocalDate(1990, 1, 1))
        val result = merge3(enc(ana), enc(ana.copy(noKnownAllergies = true)), enc(ana.copy(allergies = "Látex")), PATIENT_FIELDS)
        assertEquals(emptyList(), result.conflicts)
        val merged = json.decodeFromJsonElement(PatientSummary.serializer(), result.merged).allergiesFirst()
        assertEquals("Látex", merged.allergies)
        assertFalse(merged.noKnownAllergies)
    }
}
