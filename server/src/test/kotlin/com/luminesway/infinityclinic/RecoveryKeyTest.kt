package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.backup.WrongRecoveryPhrase
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** R-23 (A14): the recovery block opens with the phrase only and never holds the phrase or the key in clear. */
class RecoveryKeyTest {
    private val dek = "ab".repeat(32)

    @Test
    fun thePhraseUnwrapsTheKeyAndAWrongOneDoesNot() {
        val phrase = RecoveryKey.newPhrase()
        assertTrue(Regex("[A-Z2-7]{4}(-[A-Z2-7]{4}){5}").matches(phrase), phrase)
        val block = RecoveryKey.wrap(dek, phrase)
        assertEquals(dek, RecoveryKey.unwrap(block, phrase))
        assertEquals(dek, RecoveryKey.unwrap(block, phrase.lowercase().replace("-", " "))) // typed loosely
        assertFailsWith<WrongRecoveryPhrase> { RecoveryKey.unwrap(block, RecoveryKey.newPhrase()) }
    }

    @Test
    fun theBlockHoldsNeitherThePhraseNorTheKey() {
        val phrase = RecoveryKey.newPhrase()
        val block = RecoveryKey.wrap(dek, phrase)
        val raw = HexFormat.of().parseHex(dek)
        assertFalse(dek in block || phrase in block || phrase.replace("-", "") in block)
        assertFalse(Base64.getDecoder().decode(block.split('$').last()).contentEquals(raw))
        assertTrue(block.startsWith("icrecovery1\$600000\$"))
    }

    @Test
    fun anAlteredBlockIsRefused() {
        val phrase = RecoveryKey.newPhrase()
        val parts = RecoveryKey.wrap(dek, phrase).split('$').toMutableList()
        val wrapped = Base64.getDecoder().decode(parts[4]).also { it[0] = (it[0] + 1).toByte() }
        parts[4] = Base64.getEncoder().encodeToString(wrapped)
        assertFailsWith<WrongRecoveryPhrase> { RecoveryKey.unwrap(parts.joinToString("$"), phrase) }
    }
}
