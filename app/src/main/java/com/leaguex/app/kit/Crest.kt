package com.leaguex.app.kit

import com.leaguex.app.data.images.Bucket
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.LayerDrawable
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.leaguex.app.R
import com.leaguex.app.data.rows.TeamRec

/**
 * The teams the app knows, by id, so rows and cards can draw a team's crest and name from just its id. The app keeps it
 * up to date from the phone's copy (LeagueXApp); a team it doesn't know yet shows as still to be decided.
 */
object Teams {
    @Volatile
    var current: Map<String, TeamRec> = emptyMap()

    fun of(id: String?): TeamRec? = id?.let { current[it] }

    fun name(id: String?): String = of(id)?.name ?: "To be decided"

    fun code(id: String?): String = of(id)?.shortCode ?: "?"
}

/** The eight team colours the kit offers when a team is made (kit.css --team-*). */
val TEAM_COLOURS = listOf("#1F3FD1", "#0E7C66", "#E0B100", "#C62828", "#6A3FB5", "#00838F", "#EF6C00", "#37474F")

/**
 * Makes this TextView the crest of the team with [teamId]: its short code on its colour, in ink when the colour is
 * light and white otherwise. Style the view Widget.LeagueX.Crest.<Size>; with .Ring, only the circle inside the ring
 * is coloured. A team that isn't known yet gets "?" on the line colour.
 */
fun TextView.crest(teamId: String?) {
    val team = Teams.of(teamId)
    text = team?.shortCode ?: "?"
    val colour = team?.color?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: ContextCompat.getColor(context, R.color.line)
    val light = ColorUtils.calculateLuminance(colour) > 0.5
    setTextColor(ContextCompat.getColor(context, if (light || team == null) R.color.ink else R.color.on_blue))
    if (background == null) setBackgroundResource(R.drawable.bg_crest)
    val ringed = background as? LayerDrawable
    if (ringed?.findDrawableByLayerId(R.id.crest_fill) != null) {
        // Mutated, so tinting this crest doesn't tint every other ringed crest sharing the drawable.
        ringed.mutate()
        ringed.findDrawableByLayerId(R.id.crest_fill).setTint(colour)
    } else {
        backgroundTintList = ColorStateList.valueOf(colour)
    }
    // A team with a logo shows it over the code.
    picture(Bucket.LOGOS, team?.logoPath, round = false)
}
