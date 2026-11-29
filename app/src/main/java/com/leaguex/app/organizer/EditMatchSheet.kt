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
import java.time.LocalTime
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
        sheet.save.busy(true)
        lifecycleScope.launch {
            val saved = graph.matches.reschedule(match.id, Dates.iso(date, time), sheet.court.value.ifEmpty { null })
            sheet.save.busy(false)
            when (saved) {
                is Outcome.Ok -> dialog.dismiss()
                is Outcome.Failed -> sheet.root.showMessage(saved.failure.message(this@showEditMatch))
            }
        }
    }
}
