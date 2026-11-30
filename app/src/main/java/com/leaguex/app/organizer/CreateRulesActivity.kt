package com.leaguex.app.organizer

import android.os.Bundle
import androidx.core.view.isVisible
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.databinding.ActivityCreateRulesBinding
import com.leaguex.app.domain.CreateDraftStore
import com.leaguex.app.domain.DraftProblem
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.value

/** 34 Create / Rules: a league's fixtures, points, playoffs and match length. */
class CreateRulesActivity : LeagueXActivity() {

    private lateinit var b: ActivityCreateRulesBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCreateRulesBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        createTop(b.top, b.steps, step = 3)
        backOn(b.top.back)
        val draft = CreateDraftStore.draft
        val knockout = draft.kind == CompetitionRec.KIND_TOURNAMENT
        // A level knockout match goes straight to penalties: extra time and a third-place match aren't offered.
        listOf(b.extraTimeCard, b.thirdPlaceCard).forEach { it.isVisible = false }
        b.penaltiesNote.isVisible = knockout
        listOf(b.playEach, b.points, b.playoffsCard).forEach { it.isVisible = !knockout }
        b.homeAway.isChecked = draft.homeAndAway
        b.once.isChecked = !draft.homeAndAway
        b.win.setText(draft.pointsWin.toString())
        b.draw.setText(draft.pointsDraw.toString())
        b.loss.setText(draft.pointsLoss.toString())
        b.playoffs.bind(R.string.rules_playoffs, R.string.rules_playoffs_body, on = draft.playoffTeams > 0)
        b.matchLength.setSimpleItems(HALVES.map { getString(R.string.rules_halves, it) }.toTypedArray())
        b.matchLength.setText(getString(R.string.rules_halves, draft.halfMinutes), false)

        b.next.setOnClickListener {
            val half = HALVES.firstOrNull { getString(R.string.rules_halves, it) == b.matchLength.value } ?: draft.halfMinutes
            val updated = CreateDraftStore.draft.copy(
                homeAndAway = b.homeAway.isChecked,
                pointsWin = b.win.value.toIntOrNull() ?: -1,
                pointsDraw = b.draw.value.toIntOrNull() ?: -1,
                pointsLoss = b.loss.value.toIntOrNull() ?: -1,
                playoffTeams = if (!knockout && b.playoffs.toggle.isChecked) PLAYOFF_TEAMS else 0,
                halfMinutes = half,
            )
            val problems = updated.problems()
            b.win.showError(if (DraftProblem.POINTS_ORDER in problems) getString(R.string.create_points_order) else null)
            if (problems.isNotEmpty()) return@setOnClickListener
            CreateDraftStore.draft = updated
            go(CreateReviewActivity::class)
        }
    }

    private companion object {
        /** Half lengths in minutes: futsal's 20 to 30, then football's. */
        val HALVES = listOf(20, 25, 30, 35, 40, 45)

        /** Playoffs are semi-finals and a final for the top four. */
        const val PLAYOFF_TEAMS = 4
    }
}
