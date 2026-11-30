package com.leaguex.app.league

import android.os.Bundle
import androidx.core.view.isVisible
import com.google.android.material.tabs.TabLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.Tab
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.databinding.ActivityStandingsBinding
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.PointsRules
import com.leaguex.app.domain.Standings
import com.leaguex.app.domain.Stats
import com.leaguex.app.graph
import com.leaguex.app.home.bindLeagueRow
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.TableAdapter
import com.leaguex.app.kit.rows.Trail
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.news.PlayerActivity
import com.leaguex.app.news.SearchActivity
import com.leaguex.app.news.TeamActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** Which tab Standings opens on. */
enum class StandingsVersion { TABLE, BRACKET, STATS }

private data class StandingsData(
    val mine: List<MyCompetition>,
    val picked: MyCompetition?,
    val teams: List<TeamRec>,
    val matches: List<MatchRec>,
    val events: List<EventRec>,
    val members: List<MemberRec>,
    val people: List<ProfileRec>,
    val myTeams: Set<String>,
    val online: Boolean,
)

/** 15–17 Standings for the picked competition: the table worked out from results, playoffs, and player stats. */
@OptIn(ExperimentalCoroutinesApi::class)
class StandingsActivity : LeagueXActivity() {

    override val tab: Tab get() = Tab.STANDINGS

    private lateinit var b: ActivityStandingsBinding
    private var data: StandingsData? = null
    private var shownTab = R.string.standings_table

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityStandingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = null)
        bottomNav(b.bottomNav.root)
        b.top.title.setText(R.string.standings_title)
        b.top.action.setOnClickListener { go(SearchActivity::class) }
        b.goalsHead.title.setText(R.string.standings_goals)
        b.assistsHead.title.setText(R.string.standings_assists)
        b.cardsHead.title.setText(R.string.standings_cards)
        listOf(R.string.standings_table, R.string.standings_playoffs, R.string.standings_stats)
            .forEach { b.tabs.addTab(b.tabs.newTab().setText(it).setTag(it), false) }
        shownTab = if (versionOr(StandingsVersion.TABLE) == StandingsVersion.STATS) R.string.standings_stats else R.string.standings_table
        b.tabs.getTabAt(if (shownTab == R.string.standings_stats) 2 else 0)?.select()
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                shownTab = tab.tag as Int
                data?.let(::show)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        val g = graph
        combine(g.competitions.observeMine(), g.competitions.observePicked(), g.connectivity.online, g.teams.observeMine()) { mine, picked, online, myTeams ->
            Triple(mine to myTeams.map { it.id }.toSet(), picked, online)
        }.flatMapLatest { (mineAndTeams, picked, online) ->
            val (mine, myTeams) = mineAndTeams
            if (picked == null) {
                flowOf(StandingsData(mine, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), myTeams, online))
            } else {
                val id = picked.competition.id
                combine(g.teams.observeApproved(id), g.matches.observeCompetition(id), g.matches.observeCompetitionEvents(id)) { teams, matches, events ->
                    Triple(teams, matches, events)
                }.flatMapLatest { (teams, matches, events) ->
                    val ids = events.flatMap { listOfNotNull(it.playerId, it.assistId) }.distinct()
                    combine(g.teams.observePeople(ids), membersOf(teams)) { people, members ->
                        StandingsData(mine, picked, teams, matches, events, members, people, myTeams, online)
                    }
                }
            }
        }.show { render(it) }
    }

    private fun membersOf(teams: List<TeamRec>) = graph.db.members().observeSquads(teams.map { it.id })

    override fun onStart() {
        super.onStart()
        val g = graph
        refresh(
            { g.picked.id.value?.let { g.teams.refreshCompetitionTeams(it) } ?: Outcome.Ok(Unit) },
            { g.picked.id.value?.let { g.matches.refreshCompetition(it) } ?: Outcome.Ok(Unit) },
        )
    }

    private fun render(d: StandingsData) {
        data = d
        bindLeagueRow(b.league, d.mine, d.picked, d.online)
        show(d)
    }

    private fun show(d: StandingsData) {
        listOf(b.tableArea, b.playoffs.root, b.bracketArea, b.statsArea).forEach { it.isVisible = false }
        val c = d.picked?.competition
        if (c == null || d.teams.isEmpty()) {
            b.playoffs.root.isVisible = true
            b.playoffs.bind(
                R.drawable.ic_leaderboard, getString(R.string.standings_empty_title),
                getString(if (c == null) R.string.teams_empty_follow else R.string.standings_empty_body),
            )
            return
        }
        val knockoutStarted = d.matches.any { Bracket.isKnockout(it.round) }
        when (shownTab) {
            // A knockout tournament has no table: it says where the tournament stands instead.
            R.string.standings_table -> if (c.isLeague) table(d, c) else knockout(d)
            R.string.standings_playoffs -> {
                if (knockoutStarted || !c.isLeague) {
                    knockout(d)
                } else {
                    b.playoffs.root.isVisible = true
                    b.playoffs.bind(
                        R.drawable.ic_emoji_events, getString(R.string.standings_playoffs_title),
                        if (c.playoffTeams > 0) getString(R.string.standings_playoffs_after, c.playoffTeams) else getString(R.string.standings_no_playoffs),
                    )
                }
            }
            else -> stats(d)
        }
    }

    /** Who won the final, which round is being played, or that the draw is still to come. */
    private fun knockout(d: StandingsData) {
        val round = Bracket.latestRound(d.matches)
        b.playoffs.root.isVisible = true
        b.playoffs.bind(
            R.drawable.ic_emoji_events, getString(R.string.standings_knockout_title),
            Bracket.champion(d.matches)?.let { getString(R.string.standings_champion, Teams.name(it)) }
                ?: if (round.isEmpty()) getString(R.string.standings_knockout_draw) else getString(R.string.standings_knockout_round, Bracket.stageName(round.size)),
        )
    }

    private fun table(d: StandingsData, c: com.leaguex.app.data.rows.CompetitionRec) {
        b.tableArea.isVisible = true
        // The table is the league's matchdays; playoff matches don't change it.
        val table = Standings.table(d.matches.filter { !Bracket.isKnockout(it.round) }, d.teams.map { it.id }, PointsRules(c.pointsWin, c.pointsDraw, c.pointsLoss), Teams::name)
        b.table.showRows(
            TableAdapter(
                table.mapIndexed { i, r -> r.row(i + 1) },
                highlight = table.firstOrNull { it.teamId in d.myTeams }?.teamId,
                playoffAfter = c.playoffTeams.takeIf { it > 0 },
                onClick = { startActivity(screen(TeamActivity::class).putExtra(Extras.ID, it.code)) },
            ),
        )
    }

    private fun stats(d: StandingsData) {
        b.statsArea.isVisible = true
        val names = d.people.associate { it.id to it.fullName }
        val teamOf = d.members.associate { it.playerId to it.teamId }
        fun teamName(player: String) = Teams.name(teamOf[player])
        val goals = Stats.goals(d.events).take(5).map { PlayerRow(names[it.playerId] ?: "", teamName(it.playerId), Trail.Stat(it.value.toString())) to it.playerId }
        val assists = Stats.assists(d.events).take(5).map { PlayerRow(names[it.playerId] ?: "", teamName(it.playerId), Trail.Stat(it.value.toString())) to it.playerId }
        val cards = Stats.cards(d.events).take(5).map { PlayerRow(names[it.playerId] ?: "", teamName(it.playerId), Trail.Cards(it.yellow, it.red)) to it.playerId }
        fun open(list: List<Pair<PlayerRow, String>>) = { row: PlayerRow ->
            list.firstOrNull { it.first == row }?.let { startActivity(screen(PlayerActivity::class).putExtra(Extras.ID, it.second)) }
            Unit
        }
        b.goalsHead.root.isVisible = goals.isNotEmpty()
        b.assistsHead.root.isVisible = assists.isNotEmpty()
        b.cardsHead.root.isVisible = cards.isNotEmpty()
        b.goals.showRows(PlayerRowAdapter(goals.map { it.first }, compact = true, onClick = open(goals)))
        b.assists.showRows(PlayerRowAdapter(assists.map { it.first }, compact = true, onClick = open(assists)))
        b.cards.showRows(PlayerRowAdapter(cards.map { it.first }, compact = true, onClick = open(cards)))
        if (goals.isEmpty() && assists.isEmpty() && cards.isEmpty()) {
            b.statsArea.isVisible = false
            b.playoffs.root.isVisible = true
            b.playoffs.bind(R.drawable.ic_leaderboard, getString(R.string.standings_no_stats_title), getString(R.string.standings_no_stats_body))
        }
    }
}
