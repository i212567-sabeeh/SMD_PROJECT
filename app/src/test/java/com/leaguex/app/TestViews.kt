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
