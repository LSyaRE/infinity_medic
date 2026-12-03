package com.luminesway.infinityclinic.cie10

import com.luminesway.infinityclinic.foldForSearch

/** One CIE‑10 entry: its code ("J06.9") and Spanish title. */
data class Diagnosis(val code: String, val title: String)

/**
 * The CIE‑10 catalog in Spanish: look diagnoses up by code or by words, never type a code by hand.
 *
 * R-13: a stored diagnosis carries [SYSTEM] and [VERSION] next to the code, so CIE‑11 can be added later
 * without rewriting old records. The catalog text lives in [CIE10_CSV]; see `LEEME.md` beside this file for
 * its source and why it is only a subset for now.
 */
object Cie10 {
    const val SYSTEM = "CIE-10"
    const val VERSION = "2018"

    /** Parsed once, on first use, in catalog (code) order. */
    val all: List<Diagnosis> by lazy {
        CIE10_CSV.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .map { line -> line.split(';', limit = 2).let { Diagnosis(it[0].trim(), it[1].trim()) } }
            .toList()
    }

    /** The entry with exactly this code (case and the dot are ignored: "j069" finds J06.9), or null. */
    fun find(code: String): Diagnosis? = codeKey(code).let { key -> all.firstOrNull { codeKey(it.code) == key } }

    /**
     * Up to [limit] entries, in code order. A query that looks like a code ("J", "J06", "j06.9") matches by code prefix;
     * otherwise every word must start a word of the title, ignoring accents and case ("infeccion respiratoria").
     * A blank query returns nothing.
     */
    fun search(query: String, limit: Int = 20): List<Diagnosis> {
        val q = query.trim()
        if (q.isEmpty() || limit <= 0) return emptyList()
        val matches = if (CODE_LIKE.matches(q)) {
            val prefix = codeKey(q)
            all.asSequence().filter { codeKey(it.code).startsWith(prefix) }
        } else {
            val words = words(q)
            all.asSequence().filter { d -> val title = words(d.title); words.all { w -> title.any { it.startsWith(w) } } }
        }
        return matches.take(limit).toList()
    }

    private val CODE_LIKE = Regex("[A-Za-z]([0-9][0-9.]*)?")
    private fun codeKey(code: String) = code.trim().uppercase().replace(".", "")
    private fun words(text: String) = foldForSearch(text).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
}
