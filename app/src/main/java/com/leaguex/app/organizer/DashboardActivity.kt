package com.leaguex.app.organizer

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.databinding.ActivityDashboardBinding
import com.leaguex.app.databinding.SheetEditMatchBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.rows.ActionRow
import com.leaguex.app.kit.rows.ActionRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showSheet
import com.leaguex.app.kit.value
import com.leaguex.app.matchday.LineupsActivity
import com.leaguex.app.matchday.RecordMatchActivity
import com.leaguex.app.screen
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.combine

private data class DashboardData(val competition: CompetitionRec?, val matches: List<MatchRec>, val entries: List<EntryRec>)

/**
 * 37 Organizer dashboard (Extras.ID is the competition): the next match to record, team requests, and shortcuts.
 * Edit matches opens 41 Edit match for that match.
 */
class DashboardActivity : LeagueXActivity() {

    private lateinit var b: ActivityDashboardBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty() }
    private var next: MatchRec? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityDashboardBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.dashboard_title)
        backOn(b.top.back)
        b.top.action.isVisible = true
        b.top.action.setIconResource(R.drawable.ic_settings)
        b.top.action.contentDescription = getString(R.string.dashboard_settings)
        b.top.action.setOnClickListener { open(LeagueSettingsActivity::class.java) }
        b.shortcutsHead.title.setText(R.string.dashboard_shortcuts)
        b.fixtures.bind(R.drawable.ic_calendar_month, R.string.dashboard_fixtures) { open(FixturesActivity::class.java) }
        b.post.bind(R.drawable.ic_campaign, R.string.dashboard_post) { open(PostAnnouncementActivity::class.java) }
        b.editMatches.bind(R.drawable.ic_edit_calendar, R.string.dashboard_edit_matches) { next?.let(::editMatch) }
        b.settings.bind(R.drawable.ic_settings, R.string.dashboard_settings) { open(LeagueSettingsActivity::class.java) }

        val g = graph
        combine(g.competitions.observe(id), g.matches.observeCompetition(id), g.teams.observeEntries(id)) { c, matches, entries ->
            DashboardData(c, matches, entries.map { it.entry })
        }.show { render(it) }
        refresh({ g.teams.refreshCompetitionTeams(id) }, { g.matches.refreshCompetition(id) })
    }

    private fun open(target: Class<*>) = startActivity(android.content.Intent(this, target).putExtra(Extras.ID, id))

    private fun render(d: DashboardData) {
        val c = d.competition ?: return
        val rounds = d.matches.maxOfOrNull { it.round } ?: 0
        val current = d.matches.filter { !it.isFinished }.minOfOrNull { it.round }
        b.leagueLine.text = if (rounds == 0 || current == null) c.name else getString(R.string.dashboard_league_line, c.name, current, rounds)

        val match = d.matches.filter { !it.isFinished && it.homeTeamId != null }.sortedWith(compareBy({ !it.isLive }, { it.kickoffAt ?: "~" })).firstOrNull()
        next = match
        listOf(b.homeCrest, b.awayCrest, b.setLineUps, b.record).forEach { it.isVisible = match != null }
        if (match == null) {
            b.match.setText(R.string.dashboard_no_matches)
            b.matchWhen.setText(if (d.entries.count { it.status == EntryRec.STATUS_APPROVED } >= 2) R.string.dashboard_make_fixtures else R.string.dashboard_need_teams)
        } else {
            b.homeCrest.crest(match.homeTeamId)
            b.awayCrest.crest(match.awayTeamId)
            b.match.text = getString(R.string.dashboard_match, Teams.code(match.homeTeamId), Teams.code(match.awayTeamId))
            b.matchWhen.text = listOfNotNull(Dates.dayTime(match.kickoffAt), match.venue).joinToString(", ")
            b.setLineUps.setOnClickListener { startActivity(screen(LineupsActivity::class).putExtra(Extras.ID, match.id)) }
            b.record.setOnClickListener { startActivity(screen(RecordMatchActivity::class).putExtra(Extras.ID, match.id)) }
        }
        b.editMatches.root.isVisible = match != null

        val pending = d.entries.filter { it.status == EntryRec.STATUS_PENDING }
        val row = if (pending.isEmpty()) {
            ActionRow(R.drawable.ic_group_add, getString(R.string.dashboard_no_requests), getString(R.string.dashboard_share_code))
        } else {
            ActionRow(
                R.drawable.ic_group_add, resources.getQuantityString(R.plurals.home_requests, pending.size, pending.size),
                pending.joinToString(", ") { Teams.name(it.teamId) }, getString(R.string.home_review),
            )
        }
        b.requests.showRows(ActionRowAdapter(listOf(row), onAction = { open(TeamRequestsActivity::class.java) }, onClick = { open(TeamRequestsActivity::class.java) }))
    }

    /** 41 Edit match: a new date, time or court. Followers are told the match moved. */
    private fun editMatch(match: MatchRec) {
        val sheet = SheetEditMatchBinding.inflate(layoutInflater)
        sheet.head.sheetTitle.setText(R.string.edit_match_title)
        sheet.homeCrest.crest(match.homeTeamId)
        sheet.awayCrest.crest(match.awayTeamId)
        sheet.match.text = getString(R.string.dashboard_match, Teams.name(match.homeTeamId), Teams.name(match.awayTeamId))
        sheet.notify.root.isVisible = false
        val at = Dates.parse(match.kickoffAt)?.atZone(Dates.zone)
        var date: LocalDate = at?.toLocalDate() ?: LocalDate.now(Dates.zone)
        var time: LocalTime = at?.toLocalTime() ?: LocalTime.of(19, 0)
        fun showWhen() {
            val instant = date.atTime(time).atZone(Dates.zone).toInstant()
            sheet.date.setText(Dates.day(instant))
            sheet.time.setText(Dates.time(instant))
        }
        showWhen()
        sheet.court.setText(match.venue.orEmpty(), false)
        for (field in listOf(sheet.date, sheet.time)) {
            field.isFocusable = false
            field.isCursorVisible = false
        }
        sheet.date.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d -> date = LocalDate.of(y, m + 1, d); showWhen() }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        }
        sheet.time.setOnClickListener {
            TimePickerDialog(this, { _, h, min -> time = LocalTime.of(h, min); showWhen() }, time.hour, time.minute, false).show()
        }
        val dialog = showSheet(sheet.root)
        sheet.save.setOnClickListener {
            act(sheet.save, { graph.matches.reschedule(match.id, Dates.iso(date, time), sheet.court.value.ifEmpty { null }) }) { dialog.dismiss() }
        }
    }

    companion object {
        /** Extras.SHEET value that opens 41 Edit match over the dashboard. */
        const val SHEET_EDIT_MATCH = "edit_match"
    }
}
