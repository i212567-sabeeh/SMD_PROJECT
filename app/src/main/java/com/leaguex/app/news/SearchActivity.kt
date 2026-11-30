package com.leaguex.app.news

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ConcatAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Places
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
 * Search for leagues, teams and players with optional city and position filters. Offline it searches cached data.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchActivity : LeagueXActivity() {

    private lateinit var b: ActivitySearchBinding
    private val inputs = MutableStateFlow(Inputs())
    private var results = SearchResults()
    private var searched = Inputs()

    private data class Inputs(val name: String = "", val city: String? = null, val position: String? = null) {
        val filtered get() = city != null || position != null
        val active get() = name.isNotBlank() || filtered
    }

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
        inputs.value = Inputs(savedInstanceState?.getString(QUERY).orEmpty(), savedInstanceState?.getString(CITY), savedInstanceState?.getString(POSITION))
        b.query.setText(inputs.value.name)
        b.tabs.getTabAt(savedInstanceState?.getInt(TAB) ?: 0)?.select()
        updateFilterLabels()
        b.city.setOnClickListener {
            val cities = Places.provinces.flatMap(Places::citiesIn).distinct().sorted()
            chooseFilter(R.string.search_city_picker, R.string.search_any_city, cities) { city ->
                inputs.value = inputs.value.copy(city = city)
                if (city != null && b.tabs.selectedTabPosition == TEAMS) b.tabs.getTabAt(0)?.select()
            }
        }
        b.position.setOnClickListener {
            val positions = resources.getStringArray(R.array.positions).toList()
            chooseFilter(R.string.search_position_filter, R.string.search_any_position, positions) { position ->
                inputs.value = inputs.value.copy(position = position)
                if (position != null) b.tabs.getTabAt(PLAYERS)?.select()
            }
        }

        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = show()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        b.query.doAfterTextChanged { inputs.value = inputs.value.copy(name = it?.toString().orEmpty()) }
        b.query.requestFocus()

        val g = graph
        inputs.debounce(DEBOUNCE_MS).mapLatest { q -> q to g.search.search(q.name, q.city, q.position) }.show { (q, found) ->
            searched = q
            results = found
            // Teams found online may not be saved yet; rows draw crests from the directory.
            Teams.current = Teams.current + found.teams.associateBy { it.id }
            show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(QUERY, inputs.value.name)
        outState.putString(CITY, inputs.value.city)
        outState.putString(POSITION, inputs.value.position)
        outState.putInt(TAB, b.tabs.selectedTabPosition)
    }

    private fun chooseFilter(title: Int, any: Int, values: List<String>, onSelected: (String?) -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title)
            .setItems((listOf(getString(any)) + values).toTypedArray()) { _, which ->
                onSelected(values.getOrNull(which - 1))
                updateFilterLabels()
            }
            .show()
    }

    private fun updateFilterLabels() {
        b.city.text = inputs.value.city ?: getString(R.string.search_city_filter)
        b.position.text = inputs.value.position ?: getString(R.string.search_position_filter)
    }

    /** Results for the selected tab, including its empty state. */
    private fun show() {
        val count = when (b.tabs.selectedTabPosition) {
            LEAGUES -> results.leagues.size
            TEAMS -> results.teams.size
            PLAYERS -> results.players.size
            else -> results.size
        }
        val nothing = searched.active && count == 0
        b.emptyArea.isVisible = nothing
        b.results.isVisible = !nothing
        if (nothing) {
            val title = if (searched.filtered) getString(R.string.search_no_filtered_results) else getString(R.string.search_nothing, searched.name.trim())
            val action = if (searched.filtered) R.string.search_clear_filters else R.string.search_clear
            b.empty.bind(R.drawable.ic_search_off, title, getString(R.string.search_nothing_body), getString(action))
            b.empty.button.setOnClickListener {
                if (searched.filtered) {
                    inputs.value = inputs.value.copy(city = null, position = null)
                    updateFilterLabels()
                } else b.query.text = null
            }
            return
        }
        b.count.isVisible = searched.active
        val leagues = ActionRowAdapter(results.leagues.map {
            val detail = listOfNotNull(it.city, it.season).joinToString(", ").ifEmpty { getString(R.string.search_league) }
            ActionRow(R.drawable.ic_emoji_events, it.name, detail, id = it.id)
        }) { row ->
            row.id?.let { startActivity(screen(LeagueActivity::class).putExtra(Extras.ID, it)) }
        }
        val teamRows = results.teams.map { TeamRow(it.id) }
        val teams = TeamRowAdapter(teamRows) { row -> startActivity(screen(TeamActivity::class).putExtra(Extras.ID, row.code)) }
        val players = PlayerRowAdapter(results.players.map {
            val detail = listOfNotNull(it.positions.firstOrNull(), it.city).joinToString(", ").ifEmpty { null }
            PlayerRow(it.fullName, detail, id = it.id)
        }) { row ->
            row.id?.let { startActivity(screen(PlayerActivity::class).putExtra(Extras.ID, it)) }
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
        const val QUERY = "query"
        const val CITY = "city"
        const val POSITION = "position"
        const val TAB = "tab"
        const val DEBOUNCE_MS = 300L
        const val LEAGUES = 1
        const val TEAMS = 2
        const val PLAYERS = 3
    }
}
