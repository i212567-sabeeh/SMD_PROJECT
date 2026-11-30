package com.leaguex.app.news

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.NotificationRec
import com.leaguex.app.databinding.ActivityNotificationsBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.Dates
import com.leaguex.app.kit.rows.NoteRow
import com.leaguex.app.kit.rows.NoteRowAdapter
import com.leaguex.app.kit.rows.showRows
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.organizer.TeamRequestsActivity
import com.leaguex.app.players.TeamInviteActivity
import com.leaguex.app.screen
import kotlinx.coroutines.launch

/**
 * 23 Notifications: new ones first, then earlier ones, as the database wrote them. Tapping one marks it read and
 * opens what it's about; Mark all read clears the new ones' dots.
 */
class NotificationsActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityNotificationsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        backOn(b.top.back)
        b.top.title.setText(R.string.notes_title)
        b.top.actionText.isVisible = true
        b.top.actionText.setText(R.string.notes_mark_all_read)
        b.top.actionText.setOnClickListener { lifecycleScope.launch { graph.notifications.markAllRead(getString(R.string.notes_mark_all_read)) } }

        graph.notifications.observe().show { all ->
            val fresh = all.filter { it.readAt == null }
            val earlier = all.filter { it.readAt != null }
            b.top.actionText.isEnabled = fresh.isNotEmpty()
            b.fresh.showRows(NoteRowAdapter(fresh.map(::row)) { tapped -> fresh.getOrNull(fresh.map(::row).indexOf(tapped))?.let(::open) })
            b.earlier.showRows(NoteRowAdapter(earlier.map(::row)) { tapped -> earlier.getOrNull(earlier.map(::row).indexOf(tapped))?.let(::open) })
        }
        refresh({ graph.notifications.refresh() })
    }

    private fun row(n: NotificationRec) = NoteRow(
        icon = when (n.kind) {
            "goal", "result" -> R.drawable.ic_sports_soccer
            "schedule" -> R.drawable.ic_event
            "announcement" -> R.drawable.ic_campaign
            "invite" -> R.drawable.ic_group_add
            else -> R.drawable.ic_groups
        },
        title = n.title,
        body = n.body,
        time = Dates.dayTime(n.createdAt).orEmpty(),
        unread = n.readAt == null,
    )

    private fun open(n: NotificationRec) {
        lifecycleScope.launch { graph.notifications.markRead(n.id, getString(R.string.notes_mark_read), n.title) }
        notificationTarget(n)?.let(::startActivity)
    }
}

/** Where a notification leads: its match, its announcement, the invite, or the team or entry it's about. */
fun Context.notificationTarget(n: NotificationRec): Intent? = when {
    n.matchId != null -> screen(MatchActivity::class).putExtra(Extras.ID, n.matchId)
    n.announcementId != null -> screen(AnnouncementActivity::class).putExtra(Extras.ID, n.announcementId)
    n.kind == "invite" && n.teamId != null -> screen(TeamInviteActivity::class).putExtra(Extras.ID, n.teamId)
    n.kind == "entry_request" && n.competitionId != null -> screen(TeamRequestsActivity::class).putExtra(Extras.ID, n.competitionId)
    n.teamId != null -> screen(TeamActivity::class).putExtra(Extras.ID, n.teamId)
    n.competitionId != null -> screen(com.leaguex.app.league.LeagueActivity::class).putExtra(Extras.ID, n.competitionId)
    else -> null
}
