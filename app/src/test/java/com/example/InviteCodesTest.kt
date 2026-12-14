package com.example

import com.example.data.sync.InviteCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors web/tests/inviteCodes.test.ts, including the shared vectors. */
class InviteCodesTest {

    @Test
    fun checkCharactersMatchSharedVectors() {
        assertEquals('U', InviteCodes.checkCharacter("H7K9M2P"))
        assertEquals('A', InviteCodes.checkCharacter("AAAAAAA"))
        assertEquals('D', InviteCodes.checkCharacter("9999999"))
    }

    @Test
    fun alphabetHasNoLookAlikes() {
        "01ILO".forEach { assertFalse(it.toString(), it in InviteCodes.ALPHABET) }
        assertEquals(31, InviteCodes.ALPHABET.length)
    }

    @Test
    fun generatedCodesAreWellFormed() {
        repeat(500) {
            val code = InviteCodes.generate()
            assertTrue(code, Regex("^[A-HJKMNP-Z2-9]{4}-[A-HJKMNP-Z2-9]{4}$").matches(code))
            assertEquals(InviteCodes.Parsed.Valid(code), InviteCodes.parse(code))
        }
    }

    @Test
    fun acceptsSpacingLowerCaseAndMissingHyphen() {
        val code = InviteCodes.generate()
        val raw = code.replace("-", "").lowercase()
        assertEquals(InviteCodes.Parsed.Valid(code), InviteCodes.parse(" ${raw.take(4)} ${raw.drop(4)} "))
    }

    @Test
    fun catchesEveryMistypedCharacterAndEverySwapOfNeighbours() {
        repeat(200) {
            val code = InviteCodes.generate().replace("-", "")
            for (i in 0 until 8) {
                for (ch in InviteCodes.ALPHABET) {
                    if (ch == code[i]) continue
                    val typo = code.substring(0, i) + ch + code.substring(i + 1)
                    assertEquals(typo, InviteCodes.Parsed.Typo, InviteCodes.parse(typo))
                }
                if (i < 7 && code[i] != code[i + 1]) {
                    val swapped = code.substring(0, i) + code[i + 1] + code[i] + code.substring(i + 2)
                    assertEquals(swapped, InviteCodes.Parsed.Typo, InviteCodes.parse(swapped))
                }
            }
        }
    }

    @Test
    fun reportsWrongLengthSeparatelyFromTypos() {
        assertEquals(InviteCodes.Parsed.WrongLength, InviteCodes.parse("H7K9-M2P"))
        assertEquals(InviteCodes.Parsed.Valid("H7K9-M2PU"), InviteCodes.parse("H7K9-M2PU"))
        assertEquals(InviteCodes.Parsed.WrongLength, InviteCodes.parse("H7K9-M2PQ-X"))
        assertEquals(InviteCodes.Parsed.Typo, InviteCodes.parse("O1IL-ABCD"))
    }
}
