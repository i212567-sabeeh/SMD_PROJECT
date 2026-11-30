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
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.databinding.ActivityMatchesBinding
import com.leaguex.app.graph
import com.leaguex.app.home.bindLeagueRow
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.roundName
import com.leaguex.app.domain.Bracket
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.MatchRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.news.SearchActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private data class MatchesData(val mine: List<MyCompetition>, val picked: MyCompetition?, val matches: List<MatchRec>, val online: Boolean)

/** 13 Matches: the picked competition's matches, one tab per matchday or round, with live matches on top. */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchesActivity : LeagueXActivity() {

    override val tab: Tab get() = Tab.MATCHES

    private lateinit var b: ActivityMatchesBinding
    private var rounds: List<Int> = emptyList()
    private var selected: Int? = null
    private var data: MatchesData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMatchesBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = null)
        bottomNav(b.bottomNav.root)
        b.top.title.setText(R.string.matches_title)
        b.top.action.setOnClickListener { go(SearchActivity::class) }
        b.liveHead.title.setText(R.string.matches_live)
        b.empty.bind(R.drawable.ic_event_busy, getString(R.string.empty_no_matches_title), getString(R.string.empty_no_matches_body))
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                selected = rounds.getOrNull(tab.position)
                data?.let(::showRound)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        val g = graph
        combine(g.competitions.observeMine(), g.competitions.observePicked(), g.connectivity.online) { mine, picked, online -> Triple(mine, picked, online) }
            .flatMapLatest { (mine, picked, online) ->
                if (picked == null) flowOf(MatchesData(mine, null, emptyList(), online))
                else g.matches.observeCompetition(picked.competition.id).map { MatchesData(mine, picked, it, online) }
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

    private fun render(d: MatchesData) {
        data = d
        bindLeagueRow(b.league, d.mine, d.picked, d.online)
        val empty = d.matches.isEmpty()
        b.list.isVisible = !empty
        b.emptyArea.isVisible = empty
        b.tabs.isVisible = !empty
        if (empty) return
        val newRounds = d.matches.map { tabOf(it.round) }.distinct().sorted()
        if (newRounds != rounds) {
            rounds = newRounds
            val current = selected?.takeIf { it in rounds }
                ?: d.matches.filter { !it.isFinished }.minOfOrNull { tabOf(it.round) } ?: rounds.last()
            selected = current
            b.tabs.removeAllTabs()
            for (r in rounds) b.tabs.addTab(b.tabs.newTab().setText(tabName(d, r)), r == current)
        }
        val live = d.matches.filter { it.isLive }
        b.liveSection.isVisible = live.isNotEmpty()
        b.live.showRows(MatchRowAdapter(live.map { it.row(d.picked?.competition) }) { open(it.home, it.away, live) })
        showRound(d)
    }

    private fun showRound(d: MatchesData) {
        val round = selected ?: return
        // A bye isn't a match: its team just goes through.
        val matches = d.matches.filter { tabOf(it.round) == round && !it.isLive && !(Bracket.isKnockout(it.round) && it.awayTeamId == null) }
            .sortedBy { it.kickoffAt ?: "~" }
        b.dayHead.title.text = matches.firstNotNullOfOrNull { Dates.day(it.kickoffAt) } ?: tabName(d, round)
        b.day.showRows(MatchRowAdapter(matches.map { it.row(d.picked?.competition) }) { open(it.home, it.away, matches) })
    }

    /** A matchday's tab; a knockout round's matches (one per bracket slot) share one tab. */
    private fun tabOf(round: Int): Int = if (Bracket.isKnockout(round)) Bracket.code(Bracket.stage(round), 0) else round

    private fun tabName(d: MatchesData, tab: Int): String =
        if (Bracket.isKnockout(tab)) Bracket.stageName(d.matches.count { tabOf(it.round) == tab })
        else roundName(d.picked?.competition, tab, rounds.last())

    private fun open(home: String, away: String, among: List<MatchRec>) {
        among.firstOrNull { it.homeTeamId == home && it.awayTeamId == away }?.let {
            startActivity(screen(MatchActivity::class).putExtra(Extras.ID, it.id))
        }
    }
}
