package com.leaguex.app.league

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.Tab
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.rows.CompetitionRec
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
        bindTabs()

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

    private fun bindTabs() {
        val tabs = listOf(R.string.standings_table, R.string.standings_playoffs, R.string.standings_stats)
        for (title in tabs) {
            b.tabs.addTab(b.tabs.newTab().setText(title).setTag(title), false)
        }
        shownTab = when (versionOr(StandingsVersion.TABLE)) {
            StandingsVersion.STATS -> R.string.standings_stats
            else -> R.string.standings_table
        }
        b.tabs.getTabAt(tabs.indexOf(shownTab))?.select()
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                shownTab = tab.tag as Int
                data?.let(::show)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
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

    private fun table(d: StandingsData, c: CompetitionRec) {
        b.tableArea.isVisible = true
        val rules = PointsRules(c.pointsWin, c.pointsDraw, c.pointsLoss)
        val rankedTeams = Standings.table(d.matches, d.teams.map { it.id }, rules, Teams::name)
        b.table.showRows(
            TableAdapter(
                rankedTeams.mapIndexed { index, team -> team.row(index + 1) },
                highlight = rankedTeams.firstOrNull { it.teamId in d.myTeams }?.teamId,
                playoffAfter = c.playoffTeams.takeIf { it > 0 },
                onClick = { startActivity(screen(TeamActivity::class).putExtra(Extras.ID, it.code)) },
            ),
        )
    }

    private fun stats(d: StandingsData) {
        b.statsArea.isVisible = true
        val names = d.people.associate { it.id to it.fullName }
        val teamOf = d.members.associate { it.playerId to it.teamId }
        fun statRow(playerId: String, trail: Trail): Pair<PlayerRow, String> {
            val row = PlayerRow(names[playerId].orEmpty(), Teams.name(teamOf[playerId]), trail)
            return row to playerId
        }
        val goals = Stats.goals(d.events).take(5).map { statRow(it.playerId, Trail.Stat(it.value.toString())) }
        val assists = Stats.assists(d.events).take(5).map { statRow(it.playerId, Trail.Stat(it.value.toString())) }
        val cards = Stats.cards(d.events).take(5).map { statRow(it.playerId, Trail.Cards(it.yellow, it.red)) }
        b.goalsHead.root.isVisible = goals.isNotEmpty()
        b.assistsHead.root.isVisible = assists.isNotEmpty()
        b.cardsHead.root.isVisible = cards.isNotEmpty()
        showStatRows(b.goals, goals)
        showStatRows(b.assists, assists)
        showStatRows(b.cards, cards)
        if (goals.isEmpty() && assists.isEmpty() && cards.isEmpty()) {
            b.statsArea.isVisible = false
            b.playoffs.root.isVisible = true
            b.playoffs.bind(R.drawable.ic_leaderboard, getString(R.string.standings_no_stats_title), getString(R.string.standings_no_stats_body))
        }
    }

    private fun showStatRows(list: RecyclerView, rows: List<Pair<PlayerRow, String>>) {
        val adapter = PlayerRowAdapter(rows.map { it.first }, compact = true, onClick = { selected ->
            val player = rows.firstOrNull { it.first == selected }?.second
            if (player != null) startActivity(screen(PlayerActivity::class).putExtra(Extras.ID, player))
        })
        list.showRows(adapter)
    }
}
