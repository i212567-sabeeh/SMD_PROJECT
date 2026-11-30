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
import com.leaguex.app.domain.Fixtures
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.row
import com.leaguex.app.kit.rows.MatchRowAdapter
import com.leaguex.app.kit.rows.showRows
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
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
        b.publish.setOnClickListener {
            act(b.publish, { graph.matches.saveFixtures(id, if (existing.isEmpty()) plan() else emptyList()) }) { finish() }
        }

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

    /** The whole season's matches, with their kick-off times and courts. */
    private fun plan(): List<NewMatch> {
        val c = competition ?: return emptyList()
        val courts = listOfNotNull(b.court1.text.toString().takeIf { b.court1.isChecked }, b.court2.text.toString().takeIf { b.court2.isChecked })
            .ifEmpty { listOf(b.court1.text.toString()) }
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
        val made = existing.isNotEmpty()
        val enough = teams.size >= 2
        val open = competition?.status == "open"
        b.publish.isEnabled = open && (made || enough)
        b.publish.setText(when {
            !made -> R.string.fixtures_publish
            open -> R.string.fixtures_finish_publishing
            else -> R.string.fixtures_already
        })
        val matches = plan()
        val rounds = matches.maxOfOrNull { it.round } ?: 0
        b.matchdays.text = if (enough) getString(R.string.fixtures_matchdays, rounds) else getString(R.string.fixtures_need_teams)
        b.preview.text = getString(R.string.fixtures_preview, Dates.day(instantStart))
        val first = matches.filter { it.round == 1 }.map {
            MatchRec(id = "", competitionId = id, round = 1, homeTeamId = it.homeTeamId, awayTeamId = it.awayTeamId, kickoffAt = it.kickoffAt, venue = it.venue)
        }
        b.matches.isVisible = first.isNotEmpty()
        b.matches.showRows(MatchRowAdapter(first.map { it.row(competition) }))
    }
}
