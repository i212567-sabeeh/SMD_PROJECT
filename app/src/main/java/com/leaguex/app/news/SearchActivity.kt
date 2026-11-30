package com.leaguex.app.news

import android.os.Bundle
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.ConcatAdapter
import com.google.android.material.chip.Chip
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputLayout
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Places
import com.leaguex.app.data.repo.SearchFilters
import com.leaguex.app.data.repo.SearchResults
import com.leaguex.app.databinding.ActivitySearchBinding
import com.leaguex.app.databinding.SheetFiltersBinding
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
import com.leaguex.app.kit.showSheet
import com.leaguex.app.league.LeagueActivity
import com.leaguex.app.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest

/**
 * 10 Search: leagues, teams and players by name, as you type (after a 300 ms pause), with a tab for each kind, narrowed
 * by 11 Filters (a place and positions; with a filter on, no name is needed). Offline it searches what's saved on the
 * phone. 57 Empty / No search results shows when nothing matches.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchActivity : LeagueXActivity() {

    private lateinit var b: ActivitySearchBinding
    private val query = MutableStateFlow("")
    private val filters = MutableStateFlow(SearchFilters())
    private var results = SearchResults()
    private var searched = ""
    private var applied = SearchFilters()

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
        b.city.setOnClickListener { openFilters() }
        b.position.setOnClickListener { openFilters() }
        b.moreFilters.setOnClickListener { openFilters() }
        showChips()

        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = show()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        b.query.doAfterTextChanged { query.value = it?.toString().orEmpty() }
        b.query.requestFocus()

        val g = graph
        combine(query.debounce(DEBOUNCE_MS), filters) { q, f -> q to f }
            .mapLatest { (q, f) -> Triple(q, f, g.search.search(q, f)) }
            .show { (q, f, found) ->
                searched = q.trim()
                applied = f
                results = found
                // Teams found online may not be saved yet; rows draw crests from the directory.
                Teams.current = Teams.current + found.teams.associateBy { it.id }
                show()
            }
    }

    /** The results for the picked tab: All, Leagues, Teams or Players; No results when there's nothing at all. */
    private fun show() {
        val active = searched.isNotEmpty() || !applied.isEmpty
        val nothing = active && results.isEmpty
        b.emptyArea.isVisible = nothing
        b.results.isVisible = !nothing
        if (nothing) {
            if (applied.isEmpty) {
                b.empty.bind(R.drawable.ic_search_off, getString(R.string.search_nothing, searched), getString(R.string.search_nothing_body), getString(R.string.search_clear))
                b.empty.button.setOnClickListener { b.query.text = null }
            } else {
                b.empty.bind(
                    R.drawable.ic_search_off, getString(R.string.search_nothing_filtered), getString(R.string.search_nothing_filtered_body),
                    getString(R.string.search_clear_filters),
                )
                b.empty.button.setOnClickListener { apply(SearchFilters()) }
            }
            return
        }
        b.count.isVisible = active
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

    private fun apply(next: SearchFilters) {
        filters.value = next
        showChips()
    }

    /** The chips say which filters are on: the place, then the positions. */
    private fun showChips() {
        val f = filters.value
        b.city.text = f.city ?: f.province ?: getString(R.string.search_filter_place)
        b.city.isChecked = f.city != null || f.province != null
        val positions = f.positions.toList()
        b.position.text = when (positions.size) {
            0 -> getString(R.string.filters_position)
            1 -> positions.single()
            else -> getString(R.string.search_filter_positions, positions.first(), positions.size - 1)
        }
        b.position.isChecked = positions.isNotEmpty()
    }

    /** 11 Filters: a province and city, and positions. Show results applies them; Clear empties the sheet. */
    private fun openFilters() {
        showChips() // a tap toggles a checkable chip; the filters decide what it shows
        val s = SheetFiltersBinding.inflate(layoutInflater)
        s.head.sheetTitle.setText(R.string.filters_title)
        val now = filters.value
        s.province.setSimpleItems(Places.provinces.toTypedArray())
        s.city.setSimpleItems(Places.citiesIn(now.province).ifEmpty { Places.allCities }.toTypedArray())
        s.province.setText(now.province.orEmpty(), false)
        s.city.setText(now.city.orEmpty(), false)
        s.province.setOnItemClickListener { _, _, position, _ ->
            s.city.setText("", false)
            s.city.setSimpleItems(Places.citiesIn(Places.provinces[position]).toTypedArray())
        }
        s.positions.children.filterIsInstance<Chip>().forEach { it.isChecked = it.text.toString() in now.positions }
        val dialog = showSheet(s.root)
        s.clear.setOnClickListener {
            s.province.setText("", false)
            s.city.setText("", false)
            s.city.setSimpleItems(Places.allCities.toTypedArray())
            s.positions.children.filterIsInstance<Chip>().forEach { it.isChecked = false }
        }
        s.show.setOnClickListener {
            val city = s.city.text.toString().ifBlank { null }
            apply(
                SearchFilters(
                    province = s.province.text.toString().ifBlank { null } ?: city?.let(Places::provinceOf),
                    city = city,
                    positions = s.positions.children.filterIsInstance<Chip>().filter { it.isChecked }.map { it.text.toString() }.toSet(),
                ),
            )
            dialog.dismiss()
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val LEAGUES = 1
        const val TEAMS = 2
        const val PLAYERS = 3
    }
}
