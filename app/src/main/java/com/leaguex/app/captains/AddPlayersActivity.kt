package com.leaguex.app.captains

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import androidx.core.content.getSystemService
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.databinding.ActivityAddPlayersBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.Trail
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 30 Add players (Extras.ID is the team): players who aren't in the squad, nearest first, to invite; and the team's
 * invite code to copy or share.
 */
class AddPlayersActivity : LeagueXActivity() {

    private lateinit var b: ActivityAddPlayersBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }
    private val found = MutableStateFlow<List<ProfileRec>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityAddPlayersBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.add_title)
        backOn(b.top.back)

        val g = graph
        val me = g.auth.userId.orEmpty()
        combine(g.teams.observe(id), g.teams.observeSquad(id), g.teams.observeInviteCode(id), g.profiles.observe(me), found) { team, squad, code, profile, players ->
            object {
                val team = team
                val squad = squad
                val code = code
                val city = profile?.city
                val players = players
            }
        }.show { d ->
            b.city.text = d.city ?: getString(R.string.add_anywhere)
            b.shareBody.text = getString(R.string.add_share_body, d.team?.name.orEmpty())
            b.code.text = d.code ?: "…"
            val inSquad = d.squad.associateBy { it.member.playerId }
            val candidates = d.players.filter { it.id != me && inSquad[it.id]?.member?.status != MemberRec.STATUS_ACTIVE }
                .sortedBy { if (it.city != null && it.city == d.city) 0 else 1 }
            val rows = candidates.map { p ->
                val invited = inSquad[p.id]?.member?.status == MemberRec.STATUS_INVITED
                PlayerRow(p.fullName, listOfNotNull(p.positions.firstOrNull(), p.city).joinToString(", ").ifEmpty { getString(R.string.squad_no_position) }, if (invited) Trail.Pending else Trail.Invite)
            }
            b.players.showRows(
                PlayerRowAdapter(rows, onTrail = { row, trail, _ ->
                    if (trail == Trail.Invite) {
                        val player = candidates[rows.indexOf(row)]
                        act(null, { g.teams.invite(id, player.id) }) { b.root.showMessage(getString(R.string.add_invited, player.fullName)) }
                    }
                }),
            )
            val copy = { _: android.view.View ->
                d.code?.let {
                    getSystemService<ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText(getString(R.string.join_code), it))
                    b.root.showMessage(getString(R.string.add_copied))
                }
                Unit
            }
            b.copy.setOnClickListener(copy)
            b.share.setOnClickListener {
                d.code?.let { code ->
                    val text = getString(R.string.add_share_text, d.team?.name.orEmpty(), code)
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }
            }
        }
        refresh({ g.teams.refreshTeam(id) }, { g.teams.refreshInviteCode(id) })
        lifecycleScope.launch { (g.teams.searchPlayers("", null) as? Outcome.Ok)?.let { found.value = it.value } }
    }
}
