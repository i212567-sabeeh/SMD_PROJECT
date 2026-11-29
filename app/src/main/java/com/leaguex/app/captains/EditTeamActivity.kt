package com.leaguex.app.captains

import com.leaguex.app.data.Outcome
import com.leaguex.app.data.images.Bucket
import com.leaguex.app.kit.PhotoPicker
import com.leaguex.app.kit.picture
import com.leaguex.app.kit.showMessage
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityEditTeamBinding
import com.leaguex.app.domain.TeamDraft
import com.leaguex.app.domain.TeamProblem
import com.leaguex.app.graph
import com.leaguex.app.kit.TEAM_COLOURS
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.value
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * 31 Edit team: the name, short code and colour (Extras.ID is the team). Opened without an id, it makes a new team
 * you captain and hands its id back.
 */
class EditTeamActivity : LeagueXActivity() {

    private lateinit var b: ActivityEditTeamBinding
    private val id: String? by lazy { intent.getStringExtra(Extras.ID) }
    private var colour = TEAM_COLOURS.first()

    /** A new logo shows at once and uploads; the team's crest everywhere follows once it's saved. */
    private val picker = PhotoPicker(this) { picture -> uploadLogo(picture) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityEditTeamBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(if (id == null) R.string.edit_team_new else R.string.edit_team_title)
        backOn(b.top.back)
        // A new team gets its logo from Edit team once it exists.
        b.changeLogo.isVisible = id != null
        b.changeLogo.setOnClickListener { picker.showSheet(R.string.logo_title) }
        b.crest.isVisible = id != null

        val teamId = id
        if (teamId != null) {
            lifecycleScope.launch {
                graph.teams.observe(teamId).first()?.let { team ->
                    b.crest.crest(team.id)
                    b.name.setText(team.name)
                    b.code.setText(team.shortCode)
                    colour = team.color
                    swatches()
                }
            }
        }
        swatches()
        b.save.setOnClickListener { save() }
    }

    private fun uploadLogo(picture: ByteArray) {
        val teamId = id ?: return
        b.crest.picture(picture, round = false)
        act(b.changeLogo, {
            when (val uploaded = graph.images.upload(Bucket.LOGOS, picture)) {
                is Outcome.Ok -> graph.teams.setLogo(teamId, uploaded.value)
                is Outcome.Failed -> uploaded
            }
        }) { b.root.showMessage(getString(R.string.logo_saved), b.footer) }
    }

    private fun save() {
        val draft = TeamDraft(b.name.value, b.code.value, colour)
        val problems = draft.problems()
        b.name.showError(if (TeamProblem.NAME in problems) getString(R.string.edit_team_need_name) else null)
        b.code.showError(if (TeamProblem.SHORT_CODE in problems) getString(R.string.edit_team_need_code) else null)
        if (problems.isNotEmpty()) return
        val teamId = id
        if (teamId == null) {
            act(b.save, { graph.teams.createTeam(draft) }) { team ->
                setResult(Activity.RESULT_OK, Intent().putExtra(Extras.ID, team.id))
                finish()
            }
        } else {
            act(b.save, { graph.teams.updateTeam(teamId, draft) }) { finish() }
        }
    }

    /** One 36dp circle per team colour, 12dp apart; the chosen one has a blue ring 3dp outside it. */
    private fun swatches() {
        val dp = resources.displayMetrics.density
        fun px(value: Int) = (value * dp).roundToInt()
        b.swatches.removeAllViews()
        for (hex in TEAM_COLOURS) {
            val holder = FrameLayout(this).apply {
                if (hex.equals(colour, ignoreCase = true)) setBackgroundResource(R.drawable.bg_swatch_ring)
                contentDescription = getString(R.string.edit_team_cd_colour, TEAM_COLOURS.indexOf(hex) + 1)
                setOnClickListener {
                    colour = hex
                    swatches()
                }
            }
            holder.addView(
                View(this).apply {
                    setBackgroundResource(R.drawable.bg_glyph_circle)
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor(hex))
                },
                FrameLayout.LayoutParams(px(36), px(36), Gravity.CENTER),
            )
            b.swatches.addView(holder, LinearLayout.LayoutParams(px(46), px(46)).apply { marginEnd = px(2) })
        }
    }
}
