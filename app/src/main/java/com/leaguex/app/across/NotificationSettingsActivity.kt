package com.leaguex.app.across

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.message
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.databinding.ActivityNotificationSettingsBinding
import com.leaguex.app.databinding.IncludeToggleRowBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.kit.showMessage
import kotlinx.coroutines.launch

/**
 * 56 Notification settings: which kinds of notification you get for every competition you follow, in the app and by
 * push. The database checks these before it tells you anything.
 */
class NotificationSettingsActivity : LeagueXActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityNotificationSettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.notify_title)
        backOn(b.top.back)
        // Kick-off alerts come with the match reminders, and knockouts aren't offered yet.
        b.kickoff.root.isVisible = false
        b.playoffs.root.isVisible = false

        val me = graph.auth.userId.orEmpty()
        graph.notifications.observePrefs().show { stored ->
            val prefs = stored ?: PrefsRec(me)
            fun toggle(row: IncludeToggleRowBinding, icon: Int, label: Int, on: Boolean, change: (PrefsRec, Boolean) -> PrefsRec) {
                row.toggle.setOnCheckedChangeListener(null)
                row.bind(icon, label, on)
                row.toggle.setOnCheckedChangeListener { _, checked -> save(b.root, change(prefs, checked)) }
            }
            toggle(b.reminders, R.drawable.ic_alarm, R.string.notify_reminders, prefs.reminders) { p, on -> p.copy(reminders = on) }
            toggle(b.scores, R.drawable.ic_sports_soccer, R.string.notify_scores, prefs.scores) { p, on -> p.copy(scores = on) }
            toggle(b.schedule, R.drawable.ic_event, R.string.notify_schedule, prefs.schedule) { p, on -> p.copy(schedule = on) }
            toggle(b.announcements, R.drawable.ic_campaign, R.string.notify_announcements, prefs.announcements) { p, on -> p.copy(announcements = on) }
        }
        refresh({ graph.notifications.refreshPrefs() })
    }

    private fun save(root: android.view.View, prefs: PrefsRec) {
        lifecycleScope.launch {
            val saved = graph.notifications.savePrefs(prefs)
            if (saved is Outcome.Failed) root.showMessage(saved.failure.message(this@NotificationSettingsActivity))
            graph.syncPushTopics()
        }
    }
}
