package com.luminesway.infinityclinic

/**
 * [n] (0 to 999) in Spanish words, as documents spell out amounts: 3 -> "tres", 21 -> "veintiuno",
 * 135 -> "ciento treinta y cinco". R-44 asks for the rest days in numbers and words.
 */
// ponytail: up to 999; thousands need the apocope ("veintiún mil"), add it when a document counts that high.
fun numberToSpanishWords(n: Int): String {
    require(n in 0..999) { "Only 0 to 999: $n" }
    if (n == 100) return "cien"
    val hundreds = n / 100
    val rest = n % 100
    val tail = when {
        rest < 30 -> UNITS[rest]
        rest % 10 == 0 -> TENS[rest / 10]
        else -> "${TENS[rest / 10]} y ${UNITS[rest % 10]}"
    }
    if (hundreds == 0) return tail
    return if (rest == 0) HUNDREDS[hundreds] else "${HUNDREDS[hundreds]} $tail"
}

private val UNITS = listOf(
    "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez",
    "once", "doce", "trece", "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte",
    "veintiuno", "veintidós", "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve",
)
private val TENS = listOf("", "", "", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa")
private val HUNDREDS = listOf(
    "", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos", "setecientos", "ochocientos", "novecientos",
)
