package com.leaguex.app.matchday

import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityConfirmFullTimeBinding
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.Period
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.Teams
import com.leaguex.app.kit.clock
import com.leaguex.app.kit.crest
import com.leaguex.app.kit.minuteLabel
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.screen
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class FullTime(val match: MatchRec, val competition: CompetitionRec?, val events: List<EventRec>, val people: List<ProfileRec>)

/**
 * 51 Confirm full time (Extras.ID is the match): the final score, each team's scorers, the cards and substitutions,
 * and what finishing does. Finish match saves full time on the phone (it uploads like any other change), answers
 * RESULT_OK so 46 Record match closes too, and opens the finished match page.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConfirmFullTimeActivity : LeagueXActivity() {

    private lateinit var b: ActivityConfirmFullTimeBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private var shown: FullTime? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityConfirmFullTimeBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.confirm_title)
        backOn(b.top.back)

        val g = graph
        g.matches.observe(id).flatMapLatest { m ->
            if (m == null) return@flatMapLatest flowOf(null)
            combine(g.competitions.observe(m.competitionId), g.matches.observeEvents(id)) { c, events -> FullTime(m, c, events, emptyList()) }
                .flatMapLatest { f -> g.teams.observePeople(f.events.mapNotNull { it.playerId }.distinct()).map { f.copy(people = it) } }
        }.show { f -> if (f != null) render(f) }

        b.finish.setOnClickListener { finishMatch() }
        b.backToRecording.setOnClickListener { finish() }
    }

    private fun render(f: FullTime) {
        shown = f
        val m = f.match
        val names = f.people.associate { it.id to it.fullName }
        val goals = f.events.filter { it.kind == EventRec.GOAL }
        b.homeCrest.crest(m.homeTeamId)
        b.awayCrest.crest(m.awayTeamId)
        b.score.text = getString(R.string.record_score, m.homeScore, m.awayScore)
        scorers(b.homeScorers, b.homeSmallCrest, b.homeName, m.homeTeamId, goals.filter { it.teamId == m.homeTeamId }, names)
        scorers(b.awayScorers, b.awaySmallCrest, b.awayName, m.awayTeamId, goals.filter { it.teamId == m.awayTeamId }, names)
        val cards = f.events.count { it.kind == EventRec.YELLOW || it.kind == EventRec.RED }
        val subs = f.events.count { it.kind == EventRec.SUB }
        b.summary.text = listOfNotNull(
            cards.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.confirm_cards, it, it) },
            subs.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.confirm_subs, it, it) },
        ).joinToString(", ").ifEmpty { getString(R.string.confirm_nothing_else) }
    }

    /** A team's column: its crest and name, then each scorer and minute ("Zain Abbas 6'"). */
    private fun scorers(column: LinearLayout, crest: TextView, name: TextView, team: String?, goals: List<EventRec>, names: Map<String, String>) {
        crest.crest(team)
        name.text = Teams.name(team)
        // The column's first child is the team's heading; scorers come after it.
        while (column.childCount > 1) column.removeViewAt(column.childCount - 1)
        for (goal in goals) {
            column.addView(
                MaterialTextView(this).apply {
                    TextViewCompat.setTextAppearance(this, R.style.TextAppearance_LeagueX_Body_Medium)
                    val who = names[goal.playerId] ?: getString(R.string.record_player)
                    text = getString(R.string.confirm_scorer, who, goal.minuteLabel())
                },
            )
        }
    }

    private fun finishMatch() {
        val f = shown ?: return
        // A knockout match can't end level: its penalty shootout decides it.
        if (Bracket.isKnockout(f.match.round) && f.match.homeScore == f.match.awayScore) askShootout(f.match) { finishMatch(f, it) }
        else finishMatch(f, null)
    }

    /** The shootout's score, which must have a winner. */
    private fun askShootout(m: MatchRec, done: (Pair<Int, Int>) -> Unit) {
        fun field(team: String?) = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = Teams.code(team)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val home = field(m.homeTeamId)
        val away = field(m.awayTeamId)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad, 0, pad, 0)
            addView(home)
            addView(away)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.shootout_title)
            .setMessage(R.string.shootout_body)
            .setView(box)
            .setPositiveButton(R.string.shootout_save, null)
            .setNegativeButton(R.string.confirm_back, null)
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val h = home.text.toString().toIntOrNull()
            val a = away.text.toString().toIntOrNull()
            if (h == null || a == null || h == a) {
                home.error = getString(R.string.shootout_need_winner)
                return@setOnClickListener
            }
            dialog.dismiss()
            done(h to a)
        }
    }

    private fun finishMatch(f: FullTime, shootout: Pair<Int, Int>?) {
        val m = f.match
        val half = f.competition?.halfMinutes ?: 20
        val now = System.currentTimeMillis()
        val ended = m.clock().let { if (it.period == Period.FULL_TIME) it else it.endPeriod(now, half).copy(period = Period.FULL_TIME, runningSince = null) }
        val detail = getString(R.string.record_saved, Teams.code(m.homeTeamId), Teams.code(m.awayTeamId), Dates.time(Instant.now()))
        b.finish.isEnabled = false
        lifecycleScope.launch {
            graph.matches.updateClock(m, ended, MatchRec.STATUS_FINISHED, getString(R.string.record_label_full_time), detail, shootout)
            setResult(RESULT_OK)
            startActivity(screen(MatchActivity::class).putExtra(Extras.ID, m.id))
            finish()
        }
    }
}
