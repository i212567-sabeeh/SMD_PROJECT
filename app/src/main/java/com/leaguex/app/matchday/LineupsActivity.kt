package com.leaguex.app.matchday

import android.os.Bundle
import com.google.android.material.tabs.TabLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.SquadMember
import com.leaguex.app.data.repo.active
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.databinding.ActivityLineupsBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.Trail
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * 45 Line-ups (Extras.ID is the match): tick who plays for each team, one tab per team, then Start match. Line-ups are
 * saved on the phone first, so they can be set at a venue with no signal.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LineupsActivity : LeagueXActivity() {

    private lateinit var b: ActivityLineupsBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private var match: MatchRec? = null
    private var squads: Map<String, List<SquadMember>> = emptyMap()
    private val picked = mutableMapOf<String, MutableSet<String>>()
    private var teams: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityLineupsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.lineups_title)
        backOn(b.top.back)
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = show(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        b.start.setOnClickListener { start() }

        val g = graph
        g.matches.observe(id).flatMapLatest { m ->
            if (m == null) flowOf(null)
            else combine(g.teams.observeSquad(m.homeTeamId.orEmpty()), g.teams.observeSquad(m.awayTeamId.orEmpty())) { home, away -> Triple(m, home, away) }
        }.show { data ->
            val (m, home, away) = data ?: return@show
            val first = match == null
            match = m
            teams = listOfNotNull(m.homeTeamId, m.awayTeamId)
            squads = mapOf(m.homeTeamId.orEmpty() to home.active(), m.awayTeamId.orEmpty() to away.active())
            b.about.text = listOfNotNull(
                getString(R.string.dashboard_match, Teams.code(m.homeTeamId), Teams.code(m.awayTeamId)), Dates.dayTime(m.kickoffAt),
            ).joinToString(", ")
            if (first) {
                // Line-ups already set come back ticked; otherwise everyone in the squad starts ticked.
                val saved = g.matches.observeLineups(id).first()
                for (team in teams) {
                    val chosen = saved.filter { it.teamId == team }.map { it.playerId }
                    picked[team] = (chosen.ifEmpty { squads[team].orEmpty().map { it.member.playerId } }).toMutableSet()
                }
                b.tabs.removeAllTabs()
                teams.forEach { b.tabs.addTab(b.tabs.newTab().setText(Teams.name(it))) }
            }
            show(b.tabs.selectedTabPosition.coerceAtLeast(0))
        }
        refresh({ g.matches.refreshMatch(id) }, { g.db.matches().get(id)?.let { g.teams.refreshCompetitionTeams(it.competitionId) } ?: com.leaguex.app.data.Outcome.Ok(Unit) })
    }

    /** One team's squad, each player ticked or not; ticking one updates the counts in the footer. */
    private fun show(tab: Int) {
        val team = teams.getOrNull(tab) ?: return
        val chosen = picked.getOrPut(team) { mutableSetOf() }
        val squad = squads[team].orEmpty().sortedBy { it.member.shirtNumber ?: 100 }
        val rows = squad.map { PlayerRow(it.name, it.member.position, Trail.Check(it.member.playerId in chosen), it.member.shirtNumber) }
        b.squad.showRows(
            PlayerRowAdapter(rows, onTrail = pick@{ row, trail, _ ->
                val player = squad.getOrNull(rows.indexOf(row))?.member?.playerId ?: return@pick
                if ((trail as? Trail.Check)?.on == true) chosen += player else chosen -= player
                count(tab)
            }),
        )
        count(tab)
    }

    private fun count(tab: Int) {
        val mine = picked[teams.getOrNull(tab)].orEmpty().size
        val other = teams.getOrNull(1 - tab)
        b.picked.text = resources.getQuantityString(R.plurals.lineups_picked, mine, mine)
        b.otherPicked.text = getString(R.string.lineups_other_picked, Teams.name(other), picked[other].orEmpty().size)
    }

    /** Start match acts once, however fast it's tapped. */
    private var starting = false

    private fun start() {
        val m = match ?: return
        if (starting) return
        starting = true
        b.start.isEnabled = false
        val lineups = teams.flatMap { team -> picked[team].orEmpty().map { LineupRec(m.id, it, team) } }
        lifecycleScope.launch {
            graph.matches.saveLineups(m.id, lineups, getString(R.string.record_label_lineups), getString(R.string.dashboard_match, Teams.code(m.homeTeamId), Teams.code(m.awayTeamId)))
            startActivity(screen(RecordMatchActivity::class).putExtra(Extras.ID, m.id))
            finish()
        }
    }
}
