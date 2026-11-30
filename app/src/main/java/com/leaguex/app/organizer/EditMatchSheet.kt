package com.leaguex.app.organizer

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.databinding.SheetEditMatchBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.showSheet
import com.leaguex.app.kit.value
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * 41 Edit match for [match]: a new date, time or court, from the dashboard or the match's own page. Saving needs a
 * connection; the database then tells followers the match moved.
 */
fun AppCompatActivity.showEditMatch(match: MatchRec) {
    val sheet = SheetEditMatchBinding.inflate(layoutInflater)
    sheet.head.sheetTitle.setText(R.string.edit_match_title)
    sheet.homeCrest.crest(match.homeTeamId)
    sheet.awayCrest.crest(match.awayTeamId)
    sheet.match.text = getString(R.string.dashboard_match, Teams.name(match.homeTeamId), Teams.name(match.awayTeamId))
    sheet.notify.root.isVisible = false
    var kickoff = Dates.parse(match.kickoffAt)?.atZone(Dates.zone)?.toLocalDateTime()
        ?: LocalDate.now(Dates.zone).atTime(19, 0)
    fun showKickoff() {
        val instant = kickoff.atZone(Dates.zone).toInstant()
        sheet.date.setText(Dates.day(instant))
        sheet.time.setText(Dates.time(instant))
    }
    showKickoff()
    sheet.court.setText(match.venue.orEmpty(), false)
    for (field in listOf(sheet.date, sheet.time)) {
        field.isFocusable = false
        field.isCursorVisible = false
    }
    sheet.date.setOnClickListener {
        DatePickerDialog(
            this,
            { _, year, month, day ->
                kickoff = LocalDate.of(year, month + 1, day).atTime(kickoff.toLocalTime())
                showKickoff()
            },
            kickoff.year, kickoff.monthValue - 1, kickoff.dayOfMonth,
        ).show()
    }
    sheet.time.setOnClickListener {
        TimePickerDialog(
            this,
            { _, hour, minute ->
                kickoff = kickoff.toLocalDate().atTime(hour, minute)
                showKickoff()
            },
            kickoff.hour, kickoff.minute, false,
        ).show()
    }
    val dialog = showSheet(sheet.root)
    sheet.save.setOnClickListener {
        sheet.save.busy(true)
        lifecycleScope.launch {
            val kickoffAt = Dates.iso(kickoff.toLocalDate(), kickoff.toLocalTime())
            val venue = sheet.court.value.ifEmpty { null }
            val saved = graph.matches.reschedule(match.id, kickoffAt, venue)
            sheet.save.busy(false)
            when (saved) {
                is Outcome.Ok -> dialog.dismiss()
                is Outcome.Failed -> sheet.root.showMessage(saved.failure.message(this@showEditMatch))
            }
        }
    }
}
