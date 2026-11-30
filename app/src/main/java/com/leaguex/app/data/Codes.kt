package com.leaguex.app.data

import java.util.Locale

/** Join and invite codes as the backend writes them (capitals, no spaces), however they were typed. */
object Codes {
    private const val SUFFIX = 6

    /**
     * A competition's join code: its initials, a hyphen and six letters and numbers (IFL-7K2QX9). Typed without the
     * hyphen (ifl7k2qx9) it gets it back; typed with one, it stays where it was typed.
     */
    fun join(typed: String): String {
        val code = typed.filterNot(Char::isWhitespace).uppercase(Locale.ROOT)
        if ('-' in code) return code
        val initials = code.dropLast(SUFFIX)
        return if (code.length in SUFFIX + 1..SUFFIX + 3 && initials.all { it in 'A'..'Z' }) "$initials-${code.takeLast(SUFFIX)}" else code
    }

    /** A team's invite code: ten letters and numbers (7K2QXP4M9C), with any spaces or hyphens typed in it dropped. */
    fun invite(typed: String): String = typed.filterNot { it.isWhitespace() || it == '-' }.uppercase(Locale.ROOT)
}
