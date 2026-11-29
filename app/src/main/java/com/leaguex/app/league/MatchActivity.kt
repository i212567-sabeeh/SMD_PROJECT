package com.leaguex.app.league

import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.tabs.TabLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.SquadPlayer
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityMatchBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.ScoreState
import com.leaguex.app.kit.Scoreboard
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.display
import com.leaguex.app.kit.minuteText
import com.leaguex.app.kit.roundName
import com.leaguex.app.kit.rows.EventAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import com.leaguex.app.matchday.LineupsActivity
import com.leaguex.app.matchday.RecordMatchActivity
import com.leaguex.app.organizer.DashboardActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Which tab the frontend's Match page frames showed; the page now works out its state from the match. */
enum class MatchVersion { BEFORE, LIVE, FULL_TIME, PENALTIES, ORGANIZER }

private data class MatchPage(
    val match: MatchRec?,
    val competition: CompetitionRec?,
    val events: List<EventRec>,
    val lineups: List<LineupRec>,
    val members: List<MemberRec>,
    val people: List<ProfileRec>,
    val rounds: Int,
)

/**
 * 14 Match page (Extras.ID is the match): the scoreboard, then Timeline, Line-ups and Info. A live match's minute runs
 * from its clock, and the page checks the server every 15 seconds while the match is on. Its organizer gets Set
 * line-ups, Record match and Edit.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchActivity : LeagueXActivity() {

    private lateinit var b: ActivityMatchBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private var page: MatchPage? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMatchBinding.inflate(layoutInflater)
        setContentView(b.root)
        statusIcons(onBlue = true)
        fitSystemBars(top = b.blueBlock, bottom = b.content)
        backOn(b.top.back)
        b.top.action.isVisible = true
        b.top.action.contentDescription = getString(R.string.league_cd_share)
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { page?.let(::render) }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        val g = graph
        g.matches.observe(id).flatMapLatest { match ->
            val teams = listOfNotNull(match?.homeTeamId, match?.awayTeamId)
            combine(
                match?.let { g.competitions.observe(it.competitionId) } ?: flowOf(null),
                g.matches.observeEvents(id), g.matches.observeLineups(id), g.db.members().observeSquads(teams),
                match?.let { g.matches.observeCompetition(it.competitionId) } ?: flowOf(emptyList()),
            ) { c, events, lineups, members, all -> MatchPage(match, c, events, lineups, members, emptyList(), all.maxOfOrNull { it.round } ?: 1) }
                .flatMapLatest { p ->
                    val ids = (p.members.map { it.playerId } + p.events.flatMap { listOfNotNull(it.playerId, it.assistId, it.playerOnId) }).distinct()
                    g.teams.observePeople(ids).let { people -> combine(people, flowOf(Unit)) { list, _ -> p.copy(people = list) } }
                }
        }.show { p ->
            val first = page == null
            page = p
            if (first && p.match != null) b.tabs.getTabAt(if (p.match.status == MatchRec.STATUS_SCHEDULED) LINE_UPS else TIMELINE)?.select()
            render(p)
        }
        refresh({ g.matches.refreshMatch(id) })

        // The live minute ticks over, and a live match is checked with the server now and then.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var seconds = 0
                while (true) {
                    delay(1_000)
                    seconds++
                    val p = page ?: continue
                    if (p.match?.isLive == true) {
                        scoreboard(p)
                        if (seconds % 15 == 0) g.matches.refreshMatch(id)
                    }
                }
            }
        }
    }

    private fun render(p: MatchPage) {
        val m = p.match ?: return
        val c = p.competition
        b.top.title.text = roundName(c, m.round, p.rounds)
        scoreboard(p)
        b.top.action.setOnClickListener {
            val text = getString(R.string.match_share_text, Teams.name(m.homeTeamId), Teams.name(m.awayTeamId), c?.name.orEmpty())
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }
        val organizer = c != null && c.organizerId == graph.auth.userId
        listOf(b.organize, b.lineUpsNote.root, b.lineups.root, b.penalties, b.timeline, b.empty.root, b.info, b.venue.root, b.remind)
            .forEach { it.isVisible = false }
        when (b.tabs.selectedTabPosition) {
            TIMELINE -> timeline(p, m)
            LINE_UPS -> lineUps(p, m, organizer)
            else -> info(p, m)
        }
        if (organizer && !m.isFinished) {
            b.organize.isVisible = true
            b.setLineUps.setOnClickListener { startActivity(screen(LineupsActivity::class).putExtra(Extras.ID, m.id)) }
            b.record.setOnClickListener { startActivity(screen(RecordMatchActivity::class).putExtra(Extras.ID, m.id)) }
            b.edit.setOnClickListener { startActivity(screen(DashboardActivity::class).putExtra(Extras.ID, m.competitionId)) }
        }
    }

    private fun scoreboard(p: MatchPage) {
        val m = p.match ?: return
        val half = p.competition?.halfMinutes ?: 20
        val home = m.homeTeamId.orEmpty()
        val away = m.awayTeamId.orEmpty()
        val pens = m.homePens != null && m.awayPens != null
        b.scoreboard.bind(
            when {
                m.isFinished && pens -> Scoreboard(
                    home, Teams.name(home), away, Teams.name(away), ScoreState.PENALTIES, getString(R.string.match_full_time),
                    m.homeScore, m.awayScore,
                    detail = getString(R.string.match_win_on_pens, Teams.name(if (m.homePens!! > m.awayPens!!) home else away), maxOf(m.homePens, m.awayPens), minOf(m.homePens, m.awayPens)),
                )
                m.isFinished -> Scoreboard(home, Teams.name(home), away, Teams.name(away), ScoreState.FULL_TIME, getString(R.string.match_full_time), m.homeScore, m.awayScore)
                m.isLive -> Scoreboard(home, Teams.name(home), away, Teams.name(away), ScoreState.LIVE, getString(R.string.match_live, m.minuteText(half)), m.homeScore, m.awayScore)
                else -> Scoreboard(
                    home, Teams.name(home), away, Teams.name(away), ScoreState.UPCOMING, Dates.time(m.kickoffAt) ?: getString(R.string.match_time_tbc),
                    detail = listOfNotNull(Dates.day(m.kickoffAt), m.venue).joinToString(", "),
                )
            },
        )
    }

    private fun names(p: MatchPage) = p.people.associate { it.id to it.fullName }

    private fun timeline(p: MatchPage, m: MatchRec) {
        val events = p.events.reversed().mapNotNull { it.display(m, names(p)) }
        if (events.isEmpty()) {
            b.empty.root.isVisible = true
            b.empty.bind(
                R.drawable.ic_timer,
                if (m.status == MatchRec.STATUS_SCHEDULED) getString(R.string.match_kickoff_at, Dates.time(m.kickoffAt) ?: getString(R.string.match_time_tbc)) else getString(R.string.match_no_events),
                getString(R.string.match_timeline_empty),
            )
        } else {
            b.timeline.isVisible = true
            b.timeline.showRows(EventAdapter(events), divided = false)
        }
        val kicks = p.events.filter { it.kind == EventRec.PEN_SCORED || it.kind == EventRec.PEN_MISSED }
        if (kicks.isNotEmpty()) {
            b.penalties.isVisible = true
            fun row(team: String?) = kicks.filter { it.teamId == team }.map { it.kind == EventRec.PEN_SCORED }
            b.kicksHome.bind(Teams.code(m.homeTeamId), row(m.homeTeamId), row(m.homeTeamId).count { it })
            b.kicksAway.bind(Teams.code(m.awayTeamId), row(m.awayTeamId), row(m.awayTeamId).count { it })
        }
    }

    private fun lineUps(p: MatchPage, m: MatchRec, organizer: Boolean) {
        val names = names(p)
        val numbers = p.members.associate { (it.teamId to it.playerId) to it }
        fun side(team: String?) = p.lineups.filter { it.teamId == team }.map { l ->
            val member = numbers[team to l.playerId]
            SquadPlayer(member?.shirtNumber ?: 0, names[l.playerId] ?: "Player", member?.position.orEmpty())
        }.sortedBy { it.number }
        if (p.lineups.isEmpty()) {
            b.lineUpsNote.root.isVisible = true
            b.lineUpsNote.bind(R.drawable.ic_checklist, getString(R.string.match_line_ups_not_set), getString(R.string.match_line_ups_body))
            TextViewCompat.setTextAppearance(b.lineUpsNote.title, R.style.TextAppearance_LeagueX_Title_Small)
        } else {
            b.lineups.root.isVisible = true
            b.lineups.bind(m.homeTeamId.orEmpty(), side(m.homeTeamId), m.awayTeamId.orEmpty(), side(m.awayTeamId))
        }
        if (m.status == MatchRec.STATUS_SCHEDULED) {
            b.venue.root.isVisible = true
            b.venue.bind(R.drawable.ic_location_on, m.venue ?: p.competition?.venue ?: getString(R.string.match_venue_tbc), Dates.dayTime(m.kickoffAt) ?: "")
            b.remind.isVisible = !organizer
            b.remind.setOnClickListener {
                lifecycleScope.launch {
                    if (graph.competitions.follow(m.competitionId) is Outcome.Ok) b.root.showMessage(getString(R.string.home_reminder_set))
                }
            }
        }
    }

    private fun info(p: MatchPage, m: MatchRec) {
        b.info.isVisible = true
        b.infoDate.text = Dates.day(m.kickoffAt) ?: getString(R.string.match_time_tbc)
        b.infoTime.text = Dates.time(m.kickoffAt) ?: getString(R.string.match_time_tbc)
        b.infoVenue.text = m.venue ?: p.competition?.venue ?: getString(R.string.match_venue_tbc)
        b.infoCompetition.text = listOfNotNull(p.competition?.name, roundName(p.competition, m.round, p.rounds)).joinToString(", ")
    }

    private companion object {
        const val TIMELINE = 0
        const val LINE_UPS = 1
    }
}
