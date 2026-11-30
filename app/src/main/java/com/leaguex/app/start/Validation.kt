package com.leaguex.app.start

/** Checks for what people type into the account screens, before anything is sent. */
object Validation {

    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
    private val SPACES = Regex("\\s+")

    fun email(text: String): Boolean = EMAIL.matches(text.trim())

    /** At least 8 characters, as Sign up says. */
    fun password(text: String): Boolean = text.length >= 8

    /** A name in any script, 1 to 60 characters once trimmed. */
    fun name(text: String): Boolean = text.trim().length in 1..60

    /**
     * The code from a confirmation or reset email as digits 0 to 9, ignoring spaces people type or paste, and turning an
     * Urdu or Arabic keyboard's digits into the ones the server knows; null unless it's 6 to 10 digits (Supabase's code
     * length is a project setting).
     */
    fun code(text: String): String? = text.replace(SPACES, "")
        .takeIf { it.length in 6..10 && it.all(Char::isDigit) }
        ?.map { '0' + it.digitToInt() }
        ?.joinToString("")
}
