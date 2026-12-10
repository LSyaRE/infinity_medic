package com.luminesway.infinityclinic

import kotlin.uuid.Uuid

/** Length of a [newUid] in its canonical form (8-4-4-4-12 hex). Columns that store one are varchar(UID_LENGTH). */
const val UID_LENGTH = 36

/**
 * A08: a random (v4) UUID, made by whoever creates the record, so the same record has the same identity on every
 * server it syncs to and a retried create is recognised instead of duplicated (R-03, R-12). A16 uses it for patients.
 */
fun newUid(): String = Uuid.random().toString()

/**
 * Whether [s] is a UUID written exactly as [newUid] writes it (lowercase 8-4-4-4-12): what a server accepts from a
 * client. Only that spelling, so one identity can't be stored twice under two spellings.
 */
fun isValidUid(s: String): Boolean = s.length == UID_LENGTH && runCatching { Uuid.parse(s).toString() == s }.getOrDefault(false)
