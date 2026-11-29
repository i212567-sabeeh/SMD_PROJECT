package com.leaguex.app.players

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.databinding.ActivityJoinTeamBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.busy
import com.leaguex.app.kit.showError
import com.leaguex.app.kit.showMessage
import com.leaguex.app.kit.value
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/** 26 Join a team: the invite code from your captain. Join team shows the team it belongs to, to accept. */
class JoinTeamActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val b = ActivityJoinTeamBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.join_title)
        backOn(b.top.back)
        b.join.setOnClickListener {
            val code = b.code.value
            if (code.isEmpty()) return@setOnClickListener b.code.showError(getString(R.string.join_need_code))
            b.join.busy(true)
            lifecycleScope.launch {
                val preview = graph.teams.previewInvite(code)
                b.join.busy(false)
                when {
                    preview is Outcome.Ok -> startActivity(screen(TeamInviteActivity::class).putExtra(Extras.CODE, code))
                    preview is Outcome.Failed && preview.failure == Failure.NOT_FOUND -> b.code.showError(getString(R.string.join_bad_code))
                    preview is Outcome.Failed -> b.root.showMessage(preview.failure.message(this@JoinTeamActivity), b.footer)
                }
            }
        }
    }
}
