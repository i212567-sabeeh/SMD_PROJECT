package com.leaguex.app.captains

import android.app.Activity
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.databinding.ActivityRegisterTeamBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.news.TeamActivity
import com.leaguex.app.screen
import java.time.Instant
import kotlinx.coroutines.launch

/**
 * 28 Register a team: a captain picks one of their teams (or makes one) and enters it with a competition's join code.
 * The request then waits here for the organizer's approval.
 */
class RegisterTeamActivity : LeagueXActivity() {

    private lateinit var b: ActivityRegisterTeamBinding
    private var teams: List<TeamRec> = emptyList()
    private var chosen: TeamRec? = null

    /** Edit team in its "new team" mode hands back the team it made. */
    private val newTeam = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.getStringExtra(Extras.ID)?.let { id -> pendingNewTeam = id }
    }
    private var pendingNewTeam: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityRegisterTeamBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.register_title)
        backOn(b.top.back)
        b.competition.isVisible = false
        b.competitionAbout.isVisible = false

        bindActions()
        graph.teams.observeCaptained().show { updateTeams(it) }
        refresh({ graph.teams.refreshMine() })
    }

    private fun bindActions() {
        val pick = View.OnClickListener { pickTeam() }
        b.useYours.setOnClickListener(pick)
        b.useYoursRadio.setOnClickListener(pick)
        val create = View.OnClickListener { newTeam.launch(screen(EditTeamActivity::class)) }
        b.createNew.setOnClickListener(create)
        b.createNewRadio.setOnClickListener(create)
        b.send.setOnClickListener { send() }
    }

    private fun updateTeams(mine: List<TeamRec>) {
        val previousId = chosen?.id
        teams = mine
        chosen = mine.firstOrNull { it.id == pendingNewTeam }
            ?: mine.firstOrNull { it.id == previousId }
            ?: mine.firstOrNull()
        showChoice()
    }

    private fun showChoice() {
        val team = chosen
        val hasTeam = team != null
        b.useYours.isVisible = hasTeam
        b.useYours.isSelected = hasTeam
        b.useYoursRadio.isChecked = hasTeam
        b.createNew.isSelected = !hasTeam
        b.createNewRadio.isChecked = !hasTeam
        if (team != null) {
            b.useYoursCrest.crest(team.id)
            b.useYoursTeam.text = team.name
        }
    }

    /** With more than one team, tapping the card asks which. */
    private fun pickTeam() {
        if (teams.size <= 1) return showChoice()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.register_pick_team)
            .setItems(teams.map { it.name }.toTypedArray()) { _, i ->
                chosen = teams[i]
                showChoice()
            }
            .show()
    }

    private fun send() {
        val team = chosen
        if (team == null) {
            b.root.showMessage(getString(R.string.register_need_team), b.footer)
            return
        }
        val code = b.joinCode.value
        if (code.isEmpty()) return b.joinCode.showError(getString(R.string.register_need_code))
        b.joinCode.showError(null)
        b.send.busy(true)
        lifecycleScope.launch {
            val outcome = graph.teams.requestEntry(code, team.id)
            b.send.busy(false)
            when (outcome) {
                is Outcome.Ok -> waiting(team, outcome.value)
                is Outcome.Failed -> when (outcome.failure) {
                    Failure.NOT_FOUND -> b.joinCode.showError(getString(R.string.register_bad_code))
                    else -> b.root.showMessage(outcome.failure.message(this@RegisterTeamActivity), b.footer)
                }
            }
        }
    }

    /** The request is with the organizer; it shows here until they approve or decline it. */
    private fun waiting(team: TeamRec, competition: CompetitionRec) {
        b.form.isVisible = false
        b.waiting.isVisible = true
        b.send.isVisible = false
        b.backToTeam.isVisible = true
        b.empty.bind(
            R.drawable.ic_hourglass_top, getString(R.string.register_sent_title_plain),
            getString(R.string.register_sent_body, team.name, competition.name),
        )
        b.waitingCrest.crest(team.id)
        b.waitingCompetition.text = competition.name
        b.waitingSent.text = getString(R.string.register_sent_on, Dates.day(Instant.now()))
        b.backToTeam.setOnClickListener { startActivity(screen(TeamActivity::class).putExtra(Extras.ID, team.id)) }
    }
}
