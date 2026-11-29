package com.leaguex.app.players

import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.Tab
import com.leaguex.app.across.SettingsActivity
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.repo.PlayerPage
import com.leaguex.app.data.repo.Role
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.databinding.ActivityProfileBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.avatar
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.ActionRow
import com.leaguex.app.kit.rows.ActionRowAdapter
import com.leaguex.app.kit.rows.ResultRowAdapter
import com.leaguex.app.kit.rows.TeamRow
import com.leaguex.app.kit.rows.TeamRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.league.LeagueActivity
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.news.TeamActivity
import com.leaguex.app.news.matchLine
import com.leaguex.app.organizer.CreateTypeActivity
import com.leaguex.app.organizer.DashboardActivity
import com.leaguex.app.screen
import kotlinx.coroutines.flow.combine

/**
 * 24 My profile: who you are in the app, your numbers and matches as a player, your teams, the competitions you run
 * (with Create) and the ones you follow. Sections with nothing in them are left out.
 */
class ProfileActivity : LeagueXActivity() {

    override val tab: Tab get() = Tab.PROFILE

    private lateinit var b: ActivityProfileBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = null)
        bottomNav(b.bottomNav.root)
        b.top.title.setText(R.string.profile_title)
        b.top.action.setIconResource(R.drawable.ic_settings)
        b.top.action.contentDescription = getString(R.string.profile_cd_settings)
        b.top.action.setOnClickListener { go(SettingsActivity::class) }
        b.edit.setOnClickListener { go(EditProfileActivity::class) }
        b.create.setOnClickListener { go(CreateTypeActivity::class) }
        b.teamsHead.title.setText(R.string.profile_my_teams)
        b.historyHead.title.setText(R.string.player_history)
        b.runHead.title.setText(R.string.profile_you_run)
        b.followHead.title.setText(R.string.profile_following)

        val g = graph
        val me = g.auth.userId.orEmpty()
        combine(g.players.observe(me), g.competitions.observeMine(), g.profiles.observe(me)) { page, mine, profile -> Triple(page, mine, profile) }
            .show { (page, mine, profile) -> render(page.copy(profile = profile ?: page.profile), mine) }
        refresh({ g.profiles.refresh(me) }, { g.players.refresh(me) }, { g.competitions.refreshMine() })
    }

    private fun render(page: PlayerPage, mine: List<MyCompetition>) {
        val name = page.profile?.fullName.orEmpty()
        b.avatar.avatar(name, page.profile?.photoPath)
        b.name.text = name
        val runs = mine.filter { it.role == Role.ORGANIZER }.map { it.competition }
        val follows = mine.filter { it.role == Role.FOLLOWER }.map { it.competition }
        val playing = page.teams.isNotEmpty() || page.history.isNotEmpty()
        b.role.text = when {
            playing -> listOfNotNull(page.profile?.positions?.firstOrNull(), page.profile?.city).joinToString(", ")
            runs.isNotEmpty() -> getString(R.string.profile_organizer_line, page.profile?.city ?: getString(R.string.profile_no_city))
            else -> page.profile?.city.orEmpty()
        }

        b.stats.isVisible = playing
        b.played.text = page.record.apps.toString()
        b.goals.text = page.record.goals.toString()
        b.assists.text = page.record.assists.toString()
        b.cards.text = (page.record.yellow + page.record.red).toString()

        b.teamsSection.isVisible = page.teams.isNotEmpty()
        b.teams.showRows(TeamRowAdapter(page.teams.map { TeamRow(it.id) }) { row -> startActivity(screen(TeamActivity::class).putExtra(Extras.ID, row.code)) })

        b.historySection.isVisible = page.history.isNotEmpty()
        b.history.showRows(ResultRowAdapter(page.history.map { it.match.row().copy(meta = matchLine(it)) }) { row ->
            page.history.firstOrNull { it.match.homeTeamId == row.home && it.match.awayTeamId == row.away }?.let {
                startActivity(screen(MatchActivity::class).putExtra(Extras.ID, it.match.id))
            }
        })

        // Anyone can start a competition, so the section shows even before the first one.
        b.runSection.isVisible = true
        b.run.isVisible = runs.isNotEmpty()
        b.run.showRows(ActionRowAdapter(runs.map { competitionRow(it) }) { row ->
            runs.firstOrNull { it.name == row.title }?.let { startActivity(screen(DashboardActivity::class).putExtra(Extras.ID, it.id)) }
        })
        b.followSection.isVisible = follows.isNotEmpty()
        b.follow.showRows(ActionRowAdapter(follows.map { competitionRow(it) }) { row ->
            follows.firstOrNull { it.name == row.title }?.let { startActivity(screen(LeagueActivity::class).putExtra(Extras.ID, it.id)) }
        })
    }

    private fun competitionRow(c: CompetitionRec) =
        ActionRow(R.drawable.ic_emoji_events, c.name, listOfNotNull(getString(R.string.profile_league), c.city, c.season).joinToString(", "))
}
