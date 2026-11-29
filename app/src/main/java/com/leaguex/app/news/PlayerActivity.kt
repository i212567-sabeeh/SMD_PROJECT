package com.leaguex.app.news

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.PlayedMatch
import com.leaguex.app.databinding.ActivityPlayerBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.avatar
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.ResultRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.screen

/** 20 Player page (Extras.ID is the player): their position, team, numbers this season and match history. */
class PlayerActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.player_title)
        b.top.action.isVisible = false
        b.historyHead.title.setText(R.string.player_history)
        val id = intent.getStringExtra(Extras.ID).orEmpty()

        graph.players.observe(id).show { page ->
            val name = page.profile?.fullName.orEmpty()
            b.avatar.avatar(name, page.profile?.photoPath)
            b.name.text = name
            b.role.text = listOfNotNull(page.profile?.positions?.firstOrNull(), page.profile?.city).joinToString(", ")
            val team = page.teams.firstOrNull()
            b.crest.isVisible = team != null
            b.team.isVisible = team != null
            if (team != null) {
                b.crest.crest(team.id)
                b.team.text = page.teams.joinToString(", ") { it.name }
            }
            b.played.text = page.record.apps.toString()
            b.goals.text = page.record.goals.toString()
            b.assists.text = page.record.assists.toString()
            b.cards.text = (page.record.yellow + page.record.red).toString()
            b.historyHead.root.isVisible = page.history.isNotEmpty()
            b.history.showRows(ResultRowAdapter(page.history.map { it.match.row().copy(meta = matchLine(it)) }) { row ->
                page.history.firstOrNull { it.match.homeTeamId == row.home && it.match.awayTeamId == row.away }?.let { open(it) }
            })
        }
        refresh({ graph.players.refresh(id) })
    }

    private fun open(played: PlayedMatch) = startActivity(screen(MatchActivity::class).putExtra(Extras.ID, played.match.id))
}

/** "2 goals, 1 assist" for a match, or null when the player didn't score or assist. */
fun Context.matchLine(played: PlayedMatch): String? = listOfNotNull(
    played.goals.takeIf { it > 0 }?.let { if (it == 1) getString(R.string.player_goal_in_match, it) else getString(R.string.player_goals_in_match, it) },
    played.assists.takeIf { it > 0 }?.let { if (it == 1) getString(R.string.profile_one_assist) else getString(R.string.profile_assists_count, it) },
).joinToString(", ").ifEmpty { null }

/** The player page of [playerId]. */
fun Context.playerPage(playerId: String): Intent = screen(PlayerActivity::class).putExtra(Extras.ID, playerId)
