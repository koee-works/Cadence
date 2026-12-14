package com.example.data.sync

import java.security.SecureRandom

/**
 * Invite codes for shared profiles: "keycards" like H7K9-M2PU.
 *
 * - 8 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as XXXX-XXXX.
 * - The last character is a check character: the sum of each character's value times its
 *   position (1 to 7), mod 31. Because 31 is prime, this catches every single mistyped
 *   character and every swap of two neighbours before anything is sent.
 *
 * Port of web/src/sync/inviteCodes.ts; the shared test vectors are in InviteCodesTest.kt.
 */
object InviteCodes {
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val N = ALPHABET.length // 31

    /** How long a new invite code stays valid. */
    const val LIFETIME_MILLIS = 24L * 60 * 60 * 1000

    const val LENGTH_MESSAGE = "Enter the 8-character code, like H7K9-M2PU."
    const val TYPO_MESSAGE = "That code doesn’t look right. Check it for typos, or ask for a new code."

    private val random = SecureRandom()

    /** Check character for the first 7 characters: sum of value × position (1-based), mod 31. */
    fun checkCharacter(body: String): Char {
        var sum = 0
        body.forEachIndexed { i, ch ->
            val value = ALPHABET.indexOf(ch)
            require(value >= 0) { "Invalid invite character: $ch" }
            sum += (i + 1) * value
        }
        return ALPHABET[sum % N]
    }

    sealed interface Parsed {
        data class Valid(val code: String) : Parsed
        data object WrongLength : Parsed
        data object Typo : Parsed
    }

    /** Cleans up what someone typed or pasted and checks it before any lookup. */
    fun parse(raw: String): Parsed {
        val cleaned = raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        if (cleaned.length != 8) return Parsed.WrongLength
        if (cleaned.any { it !in ALPHABET } || checkCharacter(cleaned.take(7)) != cleaned[7]) return Parsed.Typo
        return Parsed.Valid("${cleaned.take(4)}-${cleaned.drop(4)}")
    }

    /** A stored code in the current format, or null (none, or a pre-keycard code). */
    fun normalize(raw: String?): String? = (parse(raw.orEmpty()) as? Parsed.Valid)?.code

    /** A new random code with its check character. */
    fun generate(): String {
        val body = String(CharArray(7) { ALPHABET[random.nextInt(N)] })
        val code = body + checkCharacter(body)
        return "${code.take(4)}-${code.drop(4)}"
    }
}
