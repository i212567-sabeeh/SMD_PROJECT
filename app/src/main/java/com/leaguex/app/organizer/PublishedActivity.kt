package com.leaguex.app.organizer

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.core.content.getSystemService
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.databinding.ActivityPublishedBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.showMessage
import com.leaguex.app.screen
import kotlinx.coroutines.flow.combine

/**
 * 36 Published: the league is live, and its join code goes to captains (copy or share it). Go to dashboard ends the
 * create flow, closing its steps.
 */
class PublishedActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityPublishedBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.text = null
        b.top.back.setIconResource(R.drawable.ic_close)
        b.top.back.contentDescription = getString(R.string.create_cd_close)
        backOn(b.top.back)

        val id = intent.getStringExtra(Extras.ID).orEmpty()
        var name = ""
        var code = ""
        combine(graph.competitions.observe(id), graph.competitions.observeJoinCode(id)) { c, joinCode -> c to joinCode }.show { (c, joinCode) ->
            name = c?.name.orEmpty()
            code = joinCode.orEmpty()
            b.live.text = getString(R.string.published_live, name)
            b.code.text = code.ifEmpty { "…" }
        }
        refresh({ graph.competitions.refreshJoinCode(id) })

        val copy = { _: android.view.View ->
            if (code.isNotEmpty()) {
                getSystemService<ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText(getString(R.string.settings_join_code), code))
                b.root.showMessage(getString(R.string.published_copied))
            }
        }
        b.copy.setOnClickListener(copy)
        b.copyIcon.setOnClickListener(copy)
        b.dashboard.setOnClickListener {
            endFlow(CreateTypeActivity::class, screen(DashboardActivity::class).putExtra(Extras.ID, id))
        }
    }
}
