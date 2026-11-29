package com.leaguex.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.robolectric.Shadows.shadowOf

/** Small helpers for reading what a screen shows in Robolectric tests. */
object TestViews {

    /** Runs everything waiting on the main thread. */
    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * Waits (up to [millis]) until [condition] holds, running the main thread meanwhile: the phone's database delivers
     * its data on a background thread, so a screen fills in a moment after it opens.
     */
    fun waitFor(millis: Long = 3_000, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < end) {
            idle()
            if (condition()) return true
            Thread.sleep(20)
        }
        idle()
        return condition()
    }

    /** The text of every shown TextView under [view] (its hint when it has no text), in tree order, as one line. */
    fun textOf(view: View): String = normalize(mutableListOf<CharSequence>().also { collect(view, it) }.joinToString(" "))

    /** Collapses runs of whitespace, non-breaking spaces included, to single spaces. */
    fun normalize(text: String): String = text.replace(WHITESPACE, " ").trim()

    private fun collect(view: View, out: MutableList<CharSequence>) {
        if (view.visibility != View.VISIBLE) return
        if (view is TextView) {
            val text = view.text
            if (!text.isNullOrEmpty()) out += text else view.hint?.let { out += it }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
    }

    private val WHITESPACE = Regex("[\\s\\u00A0]+")
}
