package com.leaguex.app.organizer

import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.repo.EntryWithTeam
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityTeamRequestsBinding
import com.leaguex.app.databinding.IncludeRequestCardBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.showMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

private data class RequestsData(val competition: CompetitionRec?, val entries: List<EntryWithTeam>, val captains: List<ProfileRec>, val code: String?)

/** 38 Team requests (Extras.ID is the competition): approve or decline each team, or add a team yourself. */
@OptIn(ExperimentalCoroutinesApi::class)
class TeamRequestsActivity : LeagueXActivity() {

    private lateinit var b: ActivityTeamRequestsBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTeamRequestsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.requests_title)
        backOn(b.top.back)
        b.addTeam.setOnClickListener { addTeam() }

        val g = graph
        combine(g.competitions.observe(id), g.teams.observeEntries(id), g.competitions.observeJoinCode(id)) { c, entries, code -> Triple(c, entries, code) }
            .flatMapLatest { (c, entries, code) ->
                g.teams.observePeople(entries.mapNotNull { it.team?.captainId }).let { people ->
                    combine(people, g.connectivity.online) { captains, _ -> RequestsData(c, entries, captains, code) }
                }
            }
            .show { render(it) }
        refresh({ g.teams.refreshCompetitionTeams(id) }, { g.competitions.refreshJoinCode(id) })
    }

    private fun render(d: RequestsData) {
        val c = d.competition ?: return
        b.about.text = getString(R.string.requests_about_plain, c.name)
        b.code.text = d.code ?: "…"
        b.share.setOnClickListener {
            val text = getString(R.string.published_share_text, c.name, d.code.orEmpty())
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }
        b.requests.removeAllViews()
        val pending = d.entries.filter { it.entry.status == EntryRec.STATUS_PENDING && it.team != null }
        if (pending.isEmpty()) {
            val card = IncludeRequestCardBinding.inflate(layoutInflater, b.requests, true)
            card.crest.isVisible = false
            card.name.setText(R.string.requests_none)
            card.meta.setText(R.string.requests_none_body)
            card.approve.isVisible = false
            card.decline.isVisible = false
            return
        }
        val captains = d.captains.associateBy { it.id }
        for (item in pending) {
            val team = item.team!!
            val card = IncludeRequestCardBinding.inflate(layoutInflater, b.requests, true)
            card.crest.crest(team.id)
            card.name.text = team.name
            card.meta.text = getString(R.string.requests_meta, captains[team.captainId]?.fullName ?: getString(R.string.teams_captain_unknown), Dates.day(item.entry.requestedAt) ?: "")
            card.approve.setOnClickListener { act(card.approve, { graph.teams.decideEntry(c.id, team.id, approve = true) }) {} }
            card.decline.setOnClickListener { act(card.decline, { graph.teams.decideEntry(c.id, team.id, approve = false) }) {} }
        }
    }

    /** Add a team yourself: find an existing team by name, and it's in straight away. */
    private fun addTeam() {
        val field = EditText(this).apply { setHint(R.string.requests_find_hint) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.requests_add)
            .setView(field)
            .setPositiveButton(R.string.requests_find) { _, _ ->
                lifecycleScope.launch {
                    when (val found = graph.teams.searchTeams(field.text.toString())) {
                        is Outcome.Failed -> b.root.showMessage(found.failure.message(this@TeamRequestsActivity))
                        is Outcome.Ok -> {
                            val teams = found.value
                            if (teams.isEmpty()) {
                                b.root.showMessage(getString(R.string.requests_none_found))
                                return@launch
                            }
                            MaterialAlertDialogBuilder(this@TeamRequestsActivity)
                                .setTitle(R.string.requests_add)
                                .setItems(teams.map { "${it.name} (${it.shortCode})" }.toTypedArray()) { _, i ->
                                    act(null, { graph.teams.addTeam(id, teams[i].id) }) { b.root.showMessage(getString(R.string.requests_added, teams[i].name)) }
                                }
                                .show()
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
