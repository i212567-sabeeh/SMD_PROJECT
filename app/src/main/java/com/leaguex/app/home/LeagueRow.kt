package com.leaguex.app.home

import android.app.Activity
import android.view.View
import com.leaguex.app.R
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.databinding.IncludeLeagueRowBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.StatusKind
import com.leaguex.app.kit.status
import com.leaguex.app.news.SearchActivity
import com.leaguex.app.screen

/**
 * A tab's competition row: the picked competition's name, and whether the phone is in sync. Tapping it opens Switch
 * league (or Search, when you follow nothing yet); picking a competition shows it on every tab.
 */
fun Activity.bindLeagueRow(row: IncludeLeagueRowBinding, mine: List<MyCompetition>, picked: MyCompetition?, online: Boolean) {
    row.leagueName.text = picked?.competition?.name ?: getString(R.string.tab_find_league)
    if (online) row.status.status(StatusKind.SYNCED_ON_BLUE, getString(R.string.home_synced))
    else row.status.status(StatusKind.OFFLINE, getString(R.string.home_offline))
    val switch = View.OnClickListener {
        if (mine.isEmpty()) startActivity(screen(SearchActivity::class))
        else showSwitchLeague(mine, picked?.competition?.id) { graph.picked.pick(it.id) }
    }
    row.leagueName.setOnClickListener(switch)
    row.switchArrow.setOnClickListener(switch)
}
