package com.luminesway.infinityclinic

private val ACCENTS = mapOf('á' to 'a', 'é' to 'e', 'í' to 'i', 'ó' to 'o', 'ú' to 'u', 'ü' to 'u', 'ñ' to 'n')

/** Lowercase and drop Spanish accents, so "lucia" finds "Lucía". */
fun foldForSearch(text: String): String = text.lowercase().map { ACCENTS[it] ?: it }.joinToString("")
