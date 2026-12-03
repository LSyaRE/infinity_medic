package com.luminesway.infinityclinic

/**
 * Whether [text] is a well-formed Ecuadorian cédula: 10 digits, province `01`–`24` or `30`, third digit below 6, and
 * the modulo-10 check digit (coefficients 2,1,2,1… on the first nine; products over 9 minus 9). Used for the
 * professional's cédula (R-42) and meant for the patient's document too (T03, R-02).
 */
fun isValidCedula(text: String): Boolean {
    if (text.length != 10 || !text.all { it in '0'..'9' }) return false
    val d = text.map { it - '0' }
    val province = d[0] * 10 + d[1]
    if ((province !in 1..24 && province != 30) || d[2] >= 6) return false
    val sum = (0 until 9).sumOf { i -> (d[i] * (2 - i % 2)).let { if (it > 9) it - 9 else it } }
    return (10 - sum % 10) % 10 == d[9]
}
