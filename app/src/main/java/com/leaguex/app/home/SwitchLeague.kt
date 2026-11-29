package com.leaguex.app.home

import android.app.Activity
import android.view.View
import android.widget.RadioButton
import com.leaguex.app.R
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.repo.Role
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.databinding.ItemSheetOptionBinding
import com.leaguex.app.databinding.SheetSwitchLeagueBinding
import com.leaguex.app.kit.showSheet
import com.leaguex.app.news.SearchActivity
import com.leaguex.app.screen

/** "League, Islamabad" or "Knockout": what a competition is and where. */
fun Activity.describe(competition: CompetitionRec): String = listOfNotNull(
    getString(if (competition.isLeague) R.string.league_kind_league else R.string.league_kind_knockout),
    competition.city,
).joinToString(", ")

/** Your part in a competition, as Switch league says it. */
fun Activity.roleText(role: Role): String = getString(
    when (role) {
        Role.ORGANIZER -> R.string.role_organizer
        Role.CAPTAIN -> R.string.role_captain
        Role.PLAYER -> R.string.role_player
        Role.FOLLOWER -> R.string.role_follower
    },
)

/** 09 Switch league: your competitions with your role in each; picking one shows it on Home and every tab. */
fun Activity.showSwitchLeague(mine: List<MyCompetition>, pickedId: String?, onPick: (CompetitionRec) -> Unit) {
    val sheet = SheetSwitchLeagueBinding.inflate(layoutInflater)
    sheet.head.sheetTitle.setText(R.string.league_switch_title)
    val dialog = showSheet(sheet.root)
    sheet.findMore.setOnClickListener {
        dialog.dismiss()
        startActivity(screen(SearchActivity::class))
    }
    val radios = mutableListOf<RadioButton>()
    mine.forEachIndexed { i, (competition, role) ->
        val row = ItemSheetOptionBinding.inflate(layoutInflater, sheet.options, true)
        row.name.text = competition.name
        row.meta.text = listOf(describe(competition), roleText(role)).joinToString(", ")
        row.radio.isChecked = competition.id == pickedId
        radios += row.radio
        val pick = View.OnClickListener {
            radios.forEachIndexed { j, radio -> radio.isChecked = j == i }
            dialog.dismiss()
            if (competition.id != pickedId) onPick(competition)
        }
        row.root.setOnClickListener(pick)
        row.radio.setOnClickListener(pick)
    }
}
