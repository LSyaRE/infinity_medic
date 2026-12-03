package com.luminesway.infinityclinic.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One field both sides changed differently since the last sync: the user picks which value stays. */
@Serializable
data class FieldConflict(val field: String, val local: JsonElement, val remote: JsonElement)

/** [merged] holds every field that merged on its own; for each of [conflicts] it holds the local value until resolved. */
data class MergeResult(val merged: JsonObject, val conflicts: List<FieldConflict>)

/**
 * Three-way merge of one record, field by field, like git: a field changed on one side only takes that change;
 * changed on both to different values is a conflict. With no [base] (never synced) a value fills an empty one, and
 * two different values are a conflict. Only [fields] are compared; anything else in the result comes from [local].
 */
fun merge3(base: JsonObject?, local: JsonObject, remote: JsonObject, fields: List<String>): MergeResult {
    val merged = local.toMutableMap()
    val conflicts = mutableListOf<FieldConflict>()
    for (field in fields) {
        val l = local[field] ?: JsonNull
        val r = remote[field] ?: JsonNull
        val b = base?.get(field) ?: JsonNull
        merged[field] = when {
            l == r -> l
            base == null && r.isEmpty() -> l
            base == null && l.isEmpty() -> r
            base != null && l == b -> r // only the server changed it
            base != null && r == b -> l // only this computer changed it
            else -> l.also { conflicts += FieldConflict(field, l, r) }
        }
    }
    return MergeResult(JsonObject(merged), conflicts)
}

private fun JsonElement.isEmpty() = this is JsonNull || (this is JsonPrimitive && isString && content.isEmpty())

/** [record] with the conflicting fields set to the side picked for each: true keeps this computer's value. */
fun resolve(record: JsonObject, conflicts: List<FieldConflict>, keepLocal: Map<String, Boolean>): JsonObject =
    JsonObject(record + conflicts.associate { it.field to if (keepLocal[it.field] != false) it.local else it.remote })
