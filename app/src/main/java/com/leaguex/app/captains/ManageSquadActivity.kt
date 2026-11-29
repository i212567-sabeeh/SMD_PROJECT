package com.leaguex.app.captains

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.repo.SquadMember
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.databinding.ActivityManageSquadBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.rows.PlayerRow
import com.leaguex.app.kit.rows.PlayerRowAdapter
import com.leaguex.app.kit.rows.Trail
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.kit.showMessage
import com.leaguex.app.screen
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 29 Manage squad (Extras.ID is the team): the captain calls a player, changes their number or position, or removes them;
 * pending invites are listed under the squad.
 */
class ManageSquadActivity : LeagueXActivity() {

    private lateinit var b: ActivityManageSquadBinding
    private val id: String by lazy { intent.getStringExtra(Extras.ID).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityManageSquadBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.footer)
        b.top.title.setText(R.string.squad_title)
        backOn(b.top.back)
        b.top.action.isVisible = false
        b.add.setOnClickListener { startActivity(screen(AddPlayersActivity::class).putExtra(Extras.ID, id)) }

        combine(graph.teams.observe(id), graph.teams.observeSquad(id)) { team, squad -> team to squad }.show { (team, squad) ->
            val active = squad.filter { it.member.status == MemberRec.STATUS_ACTIVE }.sortedBy { it.member.shirtNumber ?: 100 }
            val invited = squad.filter { it.member.status == MemberRec.STATUS_INVITED }
            b.intro.text = getString(R.string.squad_intro, team?.name.orEmpty(), active.size)
            val rows = active.map { PlayerRow(it.name, it.member.position ?: getString(R.string.squad_no_position), Trail.CallAndMore, it.member.shirtNumber) }
            b.squad.showRows(
                PlayerRowAdapter(rows, compact = true, onTrail = { row, _, button ->
                    val member = active[rows.indexOf(row)]
                    if (button.id == R.id.call) call(member) else playerMenu(button, member)
                }),
            )
            b.pending.isVisible = invited.isNotEmpty()
            b.pending.showRows(
                PlayerRowAdapter(invited.map { PlayerRow(it.name, getString(R.string.squad_invited_on, Dates.day(it.member.joinedAt) ?: ""), Trail.Pending) }, compact = true),
            )
        }
        refresh({ graph.teams.refreshTeam(id) })
    }

    /** Calls the player on the number on their profile, which only their captain and organizers can see. */
    private fun call(member: SquadMember) {
        lifecycleScope.launch {
            val phone = (graph.profiles.refreshContacts(member.member.playerId) as? Outcome.Ok)?.value?.phone
            if (phone.isNullOrBlank()) b.root.showMessage(getString(R.string.squad_no_phone, member.name), b.footer)
            else startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
        }
    }

    /** Change number, Change position and, in red, Remove from team. */
    private fun playerMenu(anchor: View, member: SquadMember) {
        val popup = PopupMenu(this, anchor, Gravity.END)
        popup.menuInflater.inflate(R.menu.menu_squad_player, popup.menu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) popup.setForceShowIcon(true)
        popup.menu.findItem(R.id.removePlayer)?.let { item ->
            item.title = SpannableString(item.title).apply {
                setSpan(ForegroundColorSpan(ContextCompat.getColor(this@ManageSquadActivity, R.color.error)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.changeNumber -> changeNumber(member)
                R.id.changePosition -> changePosition(member)
                R.id.removePlayer -> remove(member)
            }
            true
        }
        popup.show()
    }

    private fun changeNumber(member: SquadMember) {
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(member.member.shirtNumber?.toString().orEmpty())
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.squad_number_for, member.name))
            .setView(field)
            .setPositiveButton(R.string.squad_save) { _, _ ->
                val number = field.text.toString().toIntOrNull()?.takeIf { it in 0..99 }
                act(null, { graph.teams.updateMember(id, member.member.playerId, number, member.member.position) }) {}
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun changePosition(member: SquadMember) {
        val positions = resources.getStringArray(R.array.positions)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.squad_position_for, member.name))
            .setItems(positions) { _, i ->
                act(null, { graph.teams.updateMember(id, member.member.playerId, member.member.shirtNumber, positions[i]) }) {}
            }
            .show()
    }

    private fun remove(member: SquadMember) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.squad_remove_title, member.name))
            .setMessage(R.string.squad_remove_body)
            .setPositiveButton(R.string.squad_remove_confirm) { _, _ -> act(null, { graph.teams.removeMember(id, member.member.playerId) }) {} }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
