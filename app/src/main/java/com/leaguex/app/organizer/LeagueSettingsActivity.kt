package com.leaguex.app.organizer

import com.leaguex.app.data.Outcome
import com.leaguex.app.data.images.Bucket
import com.leaguex.app.kit.PhotoPicker
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.core.content.getSystemService
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityLeagueSettingsBinding
import com.leaguex.app.domain.CreateDraftStore
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.showMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/**
 * 44 League settings (Extras.ID is the competition): details and rules reopen the Create steps to change them; the
 * join code copies; End season closes the competition.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LeagueSettingsActivity : LeagueXActivity() {

    private lateinit var b: ActivityLeagueSettingsBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID) ?: graph.picked.id.value.orEmpty() }

    /** A new banner uploads, then shows on the League page for everyone. */
    private val picker = PhotoPicker(this) { picture ->
        act(null, {
            when (val uploaded = graph.images.upload(Bucket.BANNERS, picture)) {
                is Outcome.Ok -> graph.competitions.setBanner(id, uploaded.value)
                is Outcome.Failed -> uploaded
            }
        }) { b.root.showMessage(getString(R.string.banner_saved)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityLeagueSettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.settings_league_title)
        backOn(b.top.back)

        val g = graph
        g.competitions.observe(id).flatMapLatest { c ->
            combine(g.competitions.observeJoinCode(id), c?.let { g.profiles.observe(it.organizerId) } ?: flowOf(null)) { code, organizer -> Triple(c, code, organizer) }
        }.show { (c, code, organizer) ->
            if (c == null) return@show
            b.details.bind(R.drawable.ic_edit, R.string.settings_details, listOfNotNull(c.name, c.season).joinToString(", ")) {
                CreateDraftStore.startEditing(c)
                go(CreateDetailsActivity::class)
            }
            val rules = listOf(
                getString(if (c.homeAndAway) R.string.rules_line_home_away else R.string.rules_line_once),
                if (c.playoffTeams > 0) getString(R.string.rules_line_playoffs, c.playoffTeams) else getString(R.string.rules_line_no_playoffs),
            ).joinToString(", ")
            b.rules.bind(R.drawable.ic_rule, R.string.settings_rules, rules) {
                CreateDraftStore.startEditing(c)
                go(CreateRulesActivity::class)
            }
            b.banner.bind(R.drawable.ic_image, R.string.settings_banner, getString(if (c.bannerPath == null) R.string.settings_no_banner else R.string.settings_banner_set)) {
                picker.showSheet(R.string.banner_title)
            }
            b.joinCode.bind(R.drawable.ic_key, R.string.settings_join_code, code ?: "…") {
                if (code != null) {
                    getSystemService<ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText(getString(R.string.settings_join_code), code))
                    b.root.showMessage(getString(R.string.published_copied))
                }
            }
            b.organizers.bind(R.drawable.ic_group, R.string.settings_organizers, organizer?.fullName.orEmpty())
            b.endSeason.isEnabled = c.status != "finished"
            b.endSeason.setOnClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.settings_end_title)
                    .setMessage(R.string.settings_end_body)
                    .setPositiveButton(R.string.settings_end_confirm) { _, _ -> act(b.endSeason, { g.competitions.endSeason(c.id) }) {} }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
        refresh({ g.competitions.refresh(id) }, { g.competitions.refreshJoinCode(id) })
    }
}
