package com.leaguex.app.organizer

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.NewMatch
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.databinding.ActivityFixturesBinding
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.Fixtures
import com.leaguex.app.domain.PointsRules
import com.leaguex.app.domain.Standings
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.MatchRowAdapter
import com.leaguex.app.kit.rows.showRows
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import kotlin.random.Random
import kotlinx.coroutines.flow.combine

/**
 * 39 Generate fixtures (Extras.ID is the competition): every approved team plays every other (twice for home and
 * away), one matchday a week from the start date. Matches in a matchday follow each other from the first kick-off, two
 * at a time when both courts are used. Publish fixtures saves them all.
 */
class FixturesActivity : LeagueXActivity() {

    private lateinit var b: ActivityFixturesBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty() }
    private var start: LocalDate = LocalDate.now(Dates.zone).with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
    private var kickoff: LocalTime = LocalTime.of(17, 0)
    private var competition: CompetitionRec? = null
    private var teams: List<TeamRec> = emptyList()
    private var existing: List<MatchRec> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityFixturesBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.fixtures_title)
        backOn(b.top.back)

        val courts = resources.getStringArray(R.array.courts)
        b.court1.text = courts[0]
        b.court2.text = courts[1]
        b.court1.isChecked = true
        b.court2.isChecked = true
        for (field in listOf(b.start, b.kickoffs)) {
            field.isFocusable = false
            field.isCursorVisible = false
        }
        b.start.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d -> start = LocalDate.of(y, m + 1, d); preview() }, start.year, start.monthValue - 1, start.dayOfMonth).show()
        }
        b.kickoffs.setOnClickListener {
            TimePickerDialog(this, { _, h, min -> kickoff = LocalTime.of(h, min); preview() }, kickoff.hour, kickoff.minute, false).show()
        }
        b.court1.setOnCheckedChangeListener { _, _ -> preview() }
        b.court2.setOnCheckedChangeListener { _, _ -> preview() }
        b.publish.setOnClickListener { act(b.publish, { graph.matches.saveFixtures(id, plan()) }) { finish() } }

        val g = graph
        combine(g.competitions.observe(id), g.teams.observeApproved(id), g.matches.observeCompetition(id)) { c, t, m -> Triple(c, t, m) }
            .show { (c, t, m) ->
                competition = c
                teams = t
                existing = m
                preview()
            }
        refresh({ g.teams.refreshCompetitionTeams(id) }, { g.matches.refreshCompetition(id) })
    }

    /** One draw per visit, so the preview is what gets published. */
    private val drawSeed = Random.nextLong()

    /**
     * What publishing adds now: a league's season; once its last matchday is played, the playoffs (1 v 4, 2 v 3);
     * a tournament's draw; or, once every match of a knockout round has a winner, the next round.
     */
    private fun plan(): List<NewMatch> {
        val c = competition ?: return emptyList()
        return when {
            existing.isEmpty() && c.isLeague -> season(c)
            existing.isEmpty() -> if (teams.size >= 2) knockout(c, 1, Bracket.draw(teams.map { it.id }, Random(drawSeed))) else emptyList()
            existing.any { Bracket.isKnockout(it.round) } -> {
                val round = Bracket.stage(Bracket.latestRound(existing).first().round) + 1
                Bracket.nextRound(existing)?.let { knockout(c, round, it) }.orEmpty()
            }
            c.isLeague && c.playoffTeams > 0 && existing.all { it.isFinished } -> playoffs(c)
            else -> emptyList()
        }
    }

    private fun courts(): List<String> =
        listOfNotNull(b.court1.text.toString().takeIf { b.court1.isChecked }, b.court2.text.toString().takeIf { b.court2.isChecked })
            .ifEmpty { listOf(b.court1.text.toString()) }

    /** A knockout round on the picked day: matches take the kick-off slots and courts in turn; a bye needs neither. */
    private fun knockout(c: CompetitionRec, round: Int, pairs: List<Pair<String, String?>>): List<NewMatch> {
        val courts = courts()
        val slotMinutes = 2L * c.halfMinutes + 15
        var played = 0
        return pairs.mapIndexed { slot, (home, away) ->
            if (away == null) {
                NewMatch(Bracket.code(round, slot), home, null, null, null)
            } else {
                val i = played++
                val time = kickoff.plusMinutes((i / courts.size) * slotMinutes)
                NewMatch(Bracket.code(round, slot), home, away, Dates.iso(start, time), listOfNotNull(c.venue, courts[i % courts.size]).joinToString(", "))
            }
        }
    }

    /** The playoffs' first round, seeded from the league table. */
    private fun playoffs(c: CompetitionRec): List<NewMatch> {
        val table = Standings.table(existing, teams.map { it.id }, PointsRules(c.pointsWin, c.pointsDraw, c.pointsLoss), Teams::name).map { it.teamId }
        return if (table.size < c.playoffTeams) emptyList() else knockout(c, 1, Bracket.playoffSeeds(table, c.playoffTeams))
    }

    /** The whole season's matches, with their kick-off times and courts. */
    private fun season(c: CompetitionRec): List<NewMatch> {
        val courts = courts()
        val slotMinutes = 2L * c.halfMinutes + 15
        return Fixtures.roundRobin(teams.map { it.id }, c.homeAndAway).flatMap { round ->
            val day = start.plusWeeks((round.number - 1).toLong())
            round.pairs.mapIndexed { i, (home, away) ->
                val slot = i / courts.size
                val time = kickoff.plusMinutes(slot * slotMinutes)
                val court = courts[i % courts.size]
                NewMatch(round.number, home, away, Dates.iso(day, time), listOfNotNull(c.venue, court).joinToString(", "))
            }
        }
    }

    private fun preview() {
        val instantStart = start.atTime(kickoff).atZone(Dates.zone).toInstant()
        b.start.setText(Dates.day(instantStart))
        b.kickoffs.setText(getString(R.string.fixtures_first_kickoff, Dates.time(instantStart)))
        val enough = teams.size >= 2
        val matches = plan()
        val knockout = matches.any { Bracket.isKnockout(it.round) }
        val bracketStarted = existing.any { Bracket.isKnockout(it.round) }
        b.publish.isEnabled = enough && matches.isNotEmpty()
        b.publish.setText(
            when {
                matches.isEmpty() -> R.string.fixtures_already
                !knockout -> R.string.fixtures_publish
                bracketStarted -> R.string.fixtures_next_round
                competition?.isLeague == true -> R.string.fixtures_playoffs
                else -> R.string.fixtures_draw
            },
        )
        val stage = Bracket.stageName(matches.size)
        val byes = matches.count { it.isBye }
        b.matchdays.text = when {
            !enough -> getString(R.string.fixtures_need_teams)
            knockout && byes > 0 -> getString(R.string.fixtures_knockout_byes, stage, matches.size - byes, byes)
            knockout -> getString(R.string.fixtures_knockout_line, stage, matches.size)
            bracketStarted -> Bracket.champion(existing)?.let { getString(R.string.fixtures_champion, Teams.name(it)) } ?: getString(R.string.fixtures_knockout_wait)
            else -> getString(R.string.fixtures_matchdays, (matches.map { it.round } + existing.map { it.round }).maxOrNull() ?: 0)
        }
        b.preview.text = if (knockout) getString(R.string.fixtures_knockout_preview, stage, Dates.day(instantStart)) else getString(R.string.fixtures_preview, Dates.day(instantStart))
        val first = matches.filter { if (knockout) !it.isBye else it.round == 1 }.map {
            MatchRec(id = "", competitionId = id, round = it.round, homeTeamId = it.homeTeamId, awayTeamId = it.awayTeamId, kickoffAt = it.kickoffAt, venue = it.venue)
        }
        b.matches.isVisible = first.isNotEmpty()
        b.matches.showRows(MatchRowAdapter(first.map { it.row(competition) }))
    }
}
