package com.leaguex.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import kotlin.reflect.KClass

/** Intent extras every screen understands. */
object Extras {
    /** Name of the screen's version enum constant, for example "LIVE". */
    const val VERSION = "version"

    /** Name of the bottom sheet to open over the screen, as the Figma draws it. */
    const val SHEET = "sheet"

    /** True when the screen opens with its menu showing. */
    const val MENU = "menu"

    /** The id of the competition, team, match, player or announcement a screen shows. */
    const val ID = "id"

    /** A second id a screen needs, such as the competition a team page was opened from. */
    const val PARENT = "parent"

    /** A team invite code typed into Join a team, for Team invite. */
    const val CODE = "code"

    /** The email address an account screen is about (Confirm email, Reset password, Forgot password). */
    const val EMAIL = "email"

    /** True when Confirm email was opened from Log in, so a confirmed account goes to Home, not Get started. */
    const val FROM_LOG_IN = "from_log_in"

    /**
     * The one-time token of a flow's hand-over: the flow's first screen is brought back with it, which closes every
     * step above it, and then it opens the screen that LeagueXActivity.endFlow() kept for the token, and closes too.
     */
    const val THEN = "then"
}

/** The Intent that shows [target], optionally in a version, with a sheet or with its menu open. */
fun Context.screen(
    target: KClass<out Activity>,
    version: Enum<*>? = null,
    sheet: String? = null,
    menu: Boolean = false,
): Intent = Intent(this, target.java).apply {
    if (version != null) putExtra(Extras.VERSION, version.name)
    if (sheet != null) putExtra(Extras.SHEET, sheet)
    if (menu) putExtra(Extras.MENU, true)
}
