package com.leaguex.app.news

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ConcatAdapter
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.repo.SearchResults
import com.leaguex.app.databinding.ActivitySearchBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.rows.ActionRow
import com.leaguex.app.kit.rows.ActionRowAdapter
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.TeamRow
import com.leaguex.app.kit.rows.TeamRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.league.LeagueActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest

/**
 * 10 Search: leagues, teams and players by name, as you type (after a 300 ms pause), with a tab for each kind.
 * Offline it searches what's saved on the phone. 57 Empty / No search results shows when nothing matches.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchActivity : LeagueXActivity() {

    private lateinit var b: ActivitySearchBinding
    private val query = MutableStateFlow("")
    private var results = SearchResults()
    private var searched = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        backOn(b.back)
        // The Figma always shows the clear button; Material's own clear-text icon only shows while the box has focus.
        b.searchBox.endIconMode = TextInputLayout.END_ICON_CUSTOM
        b.searchBox.setEndIconDrawable(R.drawable.ic_close)
        b.searchBox.endIconContentDescription = getString(R.string.kit_cd_close)
        b.searchBox.setEndIconOnClickListener { b.query.text = null }
        // Filters are left for later: the search is by name.
        (b.city.parent as View).isVisible = false

        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = show()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        b.query.doAfterTextChanged { query.value = it?.toString().orEmpty() }
        b.query.requestFocus()

        val g = graph
        query.debounce(DEBOUNCE_MS).mapLatest { q -> q to g.search.search(q) }.show { (q, found) ->
            searched = q.trim()
            results = found
            // Teams found online may not be saved yet; rows draw crests from the directory.
            Teams.current = Teams.current + found.teams.associateBy { it.id }
            show()
        }
    }

    /** The results for the picked tab: All, Leagues, Teams or Players; No results when there's nothing at all. */
    private fun show() {
        val nothing = searched.isNotEmpty() && results.isEmpty
        b.emptyArea.isVisible = nothing
        b.results.isVisible = !nothing
        if (nothing) {
            b.empty.bind(R.drawable.ic_search_off, getString(R.string.search_nothing, searched), getString(R.string.search_nothing_body), getString(R.string.search_clear))
            b.empty.button.setOnClickListener { b.query.text = null }
            return
        }
        b.count.isVisible = searched.isNotEmpty()
        val leagues = ActionRowAdapter(results.leagues.map { ActionRow(R.drawable.ic_emoji_events, it.name, listOfNotNull(it.city, it.season).joinToString(", ").ifEmpty { getString(R.string.search_league) }) }) { row ->
            results.leagues.firstOrNull { it.name == row.title }?.let { startActivity(screen(LeagueActivity::class).putExtra(Extras.ID, it.id)) }
        }
        val teamRows = results.teams.map { TeamRow(it.id) }
        val teams = TeamRowAdapter(teamRows) { row -> startActivity(screen(TeamActivity::class).putExtra(Extras.ID, row.code)) }
        val playerRows = results.players.map { p -> PlayerRow(p.fullName, listOfNotNull(p.positions.firstOrNull(), p.city).joinToString(", ").ifEmpty { null }) }
        val players = PlayerRowAdapter(playerRows) { row ->
            results.players.getOrNull(playerRows.indexOf(row))?.let { startActivity(screen(PlayerActivity::class).putExtra(Extras.ID, it.id)) }
        }
        when (b.tabs.selectedTabPosition) {
            LEAGUES -> {
                b.count.text = resources.getQuantityString(R.plurals.search_leagues, results.leagues.size, results.leagues.size)
                b.list.showRows(leagues)
            }
            TEAMS -> {
                b.count.text = resources.getQuantityString(R.plurals.search_teams, results.teams.size, results.teams.size)
                b.list.showRows(teams)
            }
            PLAYERS -> {
                b.count.text = resources.getQuantityString(R.plurals.search_players, results.players.size, results.players.size)
                b.list.showRows(players)
            }
            else -> {
                b.count.text = resources.getQuantityString(R.plurals.search_results, results.size, results.size)
                b.list.showRows(ConcatAdapter(leagues, teams, players))
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val LEAGUES = 1
        const val TEAMS = 2
        const val PLAYERS = 3
    }
}
