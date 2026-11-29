package com.leaguex.app.news

import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.Tab
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.databinding.ActivityTeamsBinding
import com.leaguex.app.domain.PointsRules
import com.leaguex.app.domain.Standings
import com.leaguex.app.graph
import com.leaguex.app.home.bindLeagueRow
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.rows.TeamRow
import com.leaguex.app.kit.rows.TeamRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

private data class TeamsData(
    val mine: List<MyCompetition>,
    val picked: MyCompetition?,
    val teams: List<TeamRec>,
    val matches: List<MatchRec>,
    val captains: List<ProfileRec>,
    val online: Boolean,
)

/** 18 Teams: the picked competition's teams, in table order for a league. A team opens its page. */
@OptIn(ExperimentalCoroutinesApi::class)
class TeamsActivity : LeagueXActivity() {

    override val tab: Tab get() = Tab.TEAMS

    private lateinit var b: ActivityTeamsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTeamsBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = null)
        bottomNav(b.bottomNav.root)
        b.top.title.setText(R.string.teams_title)
        b.top.action.setOnClickListener { go(SearchActivity::class) }

        val g = graph
        combine(g.competitions.observeMine(), g.competitions.observePicked(), g.connectivity.online) { mine, picked, online -> Triple(mine, picked, online) }
            .flatMapLatest { (mine, picked, online) ->
                if (picked == null) flowOf(TeamsData(mine, null, emptyList(), emptyList(), emptyList(), online))
                else {
                    val id = picked.competition.id
                    combine(g.teams.observeApproved(id), g.matches.observeCompetition(id)) { teams, matches -> teams to matches }
                        .flatMapLatest { (teams, matches) ->
                            g.teams.observePeople(teams.map { it.captainId }).let { people ->
                                combine(people, flowOf(Unit)) { captains, _ -> TeamsData(mine, picked, teams, matches, captains, online) }
                            }
                        }
                }
            }
            .show { render(it) }
    }

    override fun onStart() {
        super.onStart()
        val g = graph
        refresh(
            { g.picked.id.value?.let { g.teams.refreshCompetitionTeams(it) } ?: Outcome.Ok(Unit) },
            { g.picked.id.value?.let { g.matches.refreshCompetition(it) } ?: Outcome.Ok(Unit) },
        )
    }

    private fun render(d: TeamsData) {
        bindLeagueRow(b.league, d.mine, d.picked, d.online)
        val c = d.picked?.competition
        b.list.isVisible = d.teams.isNotEmpty()
        b.empty.root.isVisible = d.teams.isEmpty()
        if (d.teams.isEmpty()) {
            b.empty.bind(
                R.drawable.ic_shield, getString(R.string.teams_empty_title),
                getString(if (c == null) R.string.teams_empty_follow else R.string.teams_empty_body),
            )
            return
        }
        val captains = d.captains.associateBy { it.id }
        val table = Standings.table(d.matches, d.teams.map { it.id }, PointsRules(c?.pointsWin ?: 3, c?.pointsDraw ?: 1, c?.pointsLoss ?: 0), Teams::name)
        val ordered = if (c?.isLeague == true) table.map { it.teamId } else d.teams.sortedBy { it.name }.map { it.id }
        val rows = ordered.mapNotNull { teamId ->
            val team = d.teams.firstOrNull { it.id == teamId } ?: return@mapNotNull null
            val line = table.firstOrNull { it.teamId == teamId }
            val captain = captains[team.captainId]?.fullName ?: getString(R.string.teams_captain_unknown)
            TeamRow(team.id, if (c?.isLeague == true && line != null) getString(R.string.teams_meta, captain, line.p, line.pts) else getString(R.string.teams_meta_short, captain))
        }
        b.list.showRows(TeamRowAdapter(rows) { startActivity(screen(TeamActivity::class).putExtra(Extras.ID, it.code)) })
    }
}
