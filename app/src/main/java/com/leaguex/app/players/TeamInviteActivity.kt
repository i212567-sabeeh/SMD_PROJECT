package com.leaguex.app.players

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.rows.TeamPreview
import com.leaguex.app.databinding.ActivityTeamInviteBinding
import com.leaguex.app.graph
import android.content.res.ColorStateList
import android.graphics.Color
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.showMessage
import com.leaguex.app.news.TeamActivity
import com.leaguex.app.screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 27 Team invite: the team behind an invite code (Extras.CODE), or an invite the captain sent you (Extras.ID is the team).
 * Accept joins the team and opens its page; Decline closes the invite.
 */
class TeamInviteActivity : LeagueXActivity() {

    private lateinit var b: ActivityTeamInviteBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTeamInviteBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.invite_title)
        b.top.back.setIconResource(R.drawable.ic_close)
        b.top.back.contentDescription = getString(R.string.invite_cd_close)
        backOn(b.top.back)
        b.league.isVisible = false
        b.cup.isVisible = false

        val code = intent.getStringExtra(Extras.CODE)
        val teamId = intent.getStringExtra(Extras.ID)
        lifecycleScope.launch {
            if (code != null) {
                when (val preview = graph.teams.previewInvite(code)) {
                    is Outcome.Ok -> show(preview.value)
                    is Outcome.Failed -> b.headline.text = preview.failure.message(this@TeamInviteActivity)
                }
            } else if (teamId != null) {
                graph.teams.refreshTeam(teamId)
                val team = graph.teams.observe(teamId).first()
                val captain = team?.let { graph.profiles.observe(it.captainId).first() }
                if (team != null) show(TeamPreview(team.id, team.name, team.shortCode, team.color, team.logoPath, captain?.fullName.orEmpty()))
            }
        }

        b.accept.setOnClickListener {
            act(b.accept, {
                if (code != null) graph.teams.joinTeam(code) else graph.teams.respondInvite(teamId.orEmpty(), accept = true).let { o ->
                    if (o is Outcome.Ok) Outcome.Ok(teamId.orEmpty()) else o as Outcome.Failed
                }
            }) { joined ->
                b.root.showMessage(getString(R.string.invite_joined))
                endFlow(JoinTeamActivity::class, screen(TeamActivity::class).putExtra(Extras.ID, joined))
            }
        }
        b.decline.setOnClickListener {
            if (teamId != null && code == null) act(b.decline, { graph.teams.respondInvite(teamId, accept = false) }) { finish() }
            else finish()
        }
    }

    private fun show(team: TeamPreview) {
        b.crest.crest(team.id)
        if (Teams.of(team.id) == null) {
            // A team this phone hasn't loaded yet: draw its crest from the preview.
            b.crest.text = team.shortCode
            runCatching { Color.parseColor(team.color) }.getOrNull()?.let { b.crest.backgroundTintList = ColorStateList.valueOf(it) }
            b.crest.setTextColor(getColor(R.color.on_blue))
        }
        b.headline.text = getString(R.string.invite_headline, team.captainName.ifBlank { getString(R.string.invite_a_captain) }, team.name)
        b.about.text = resources.getQuantityString(R.plurals.invite_members, team.members, team.members)
    }
}
