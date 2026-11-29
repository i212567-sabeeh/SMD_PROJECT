package com.leaguex.app.organizer

import android.os.Bundle
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityCreateReviewBinding
import com.leaguex.app.domain.CreateDraftStore
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.screen

/**
 * 35 Create / Review: everything chosen, each step with Edit, then Publish league. When League settings is changing a
 * league, the button saves the changes instead and goes back.
 */
class CreateReviewActivity : LeagueXActivity() {

    private lateinit var b: ActivityCreateReviewBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCreateReviewBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        createTop(b.top, b.steps, step = 4)
        backOn(b.top.back)
    }

    override fun onStart() {
        super.onStart()
        val d = CreateDraftStore.draft
        b.type.bind(getString(R.string.create_step_type), listOf(getString(R.string.type_league))) {
            returnTo(CreateTypeActivity::class, CreateKind.LEAGUE)
        }
        b.details.bind(
            getString(R.string.create_step_details),
            listOfNotNull(
                listOf(d.name, d.season).filter { it.isNotBlank() }.joinToString(", "),
                listOfNotNull(d.city, d.province).joinToString(", ").ifBlank { null },
                d.venue.ifBlank { null },
            ),
        ) { returnTo(CreateDetailsActivity::class) }
        b.rules.bind(
            getString(R.string.create_step_rules),
            listOf(
                getString(if (d.homeAndAway) R.string.rules_line_home_away else R.string.rules_line_once),
                getString(R.string.rules_line_points, d.pointsWin, d.pointsDraw, d.pointsLoss),
                if (d.playoffTeams > 0) getString(R.string.rules_line_playoffs, d.playoffTeams) else getString(R.string.rules_line_no_playoffs),
                getString(R.string.rules_halves, d.halfMinutes),
            ),
        ) { returnTo(CreateRulesActivity::class) }

        val editing = CreateDraftStore.editing
        b.publish.setText(if (editing != null) R.string.review_save else R.string.review_publish)
        b.publish.setOnClickListener {
            if (editing != null) {
                act(b.publish, { graph.competitions.update(editing, d) }) {
                    CreateDraftStore.startNew()
                    returnTo(LeagueSettingsActivity::class)
                }
            } else {
                act(b.publish, { graph.competitions.create(d) }) { created ->
                    CreateDraftStore.startNew()
                    startActivity(screen(PublishedActivity::class).putExtra(Extras.ID, created.id))
                }
            }
        }
    }
}
