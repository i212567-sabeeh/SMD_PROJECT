package com.leaguex.app.across

import android.content.Intent
import android.os.Bundle
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.leaguex.app.LeagueXActivity
import com.leaguex.app.R
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.databinding.ActivitySettingsBinding
import com.leaguex.app.graph
import com.leaguex.app.kit.bind
import com.leaguex.app.players.EditProfileActivity
import com.leaguex.app.screen
import com.leaguex.app.start.WelcomeActivity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 55 Settings: the account, notifications and offline storage, then Log out, which goes back to Welcome with nothing
 * left behind it. Logging out with changes still waiting to upload asks first, since they'd be lost.
 */
class SettingsActivity : LeagueXActivity() {

    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(top = b.root, bottom = b.content)
        b.top.title.setText(R.string.settings_title)
        backOn(b.top.back)

        val g = graph
        val me = g.auth.userId.orEmpty()
        g.profiles.observeContacts(me).show { contacts ->
            b.account.bind(R.drawable.ic_person, R.string.settings_account, contacts?.email.orEmpty()) { go(EditProfileActivity::class) }
        }
        g.notifications.observePrefs().show { prefs ->
            b.notifications.bind(R.drawable.ic_notifications, R.string.settings_notifications, notificationsLine(prefs ?: PrefsRec(me))) {
                go(NotificationSettingsActivity::class)
            }
        }
        refresh({ g.profiles.refreshContacts(me) }, { g.notifications.refreshPrefs() })
        b.offlineStorage.bind(R.drawable.ic_download_for_offline, R.string.settings_offline, savedSize()) { go(SyncStatusActivity::class) }
        // There's no help page yet, so the row isn't offered.
        b.help.root.isVisible = false
        b.logOut.bind(R.drawable.ic_logout, R.string.settings_log_out, "", danger = true) {
            lifecycleScope.launch {
                val waiting = g.db.outbox().observe().first().size
                if (waiting > 0) confirmLogOut(waiting) else logOut()
            }
        }
    }

    /** "Reminders, scores, schedule changes, announcements", as the notification settings stand. */
    private fun notificationsLine(p: PrefsRec): String = listOfNotNull(
        getString(R.string.settings_note_reminders).takeIf { p.reminders },
        getString(R.string.settings_note_scores).takeIf { p.scores },
        getString(R.string.settings_note_schedule).takeIf { p.schedule },
        getString(R.string.settings_note_news).takeIf { p.announcements },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { getString(R.string.settings_notifications_off) }

    /** How much the phone's copy takes: the database and its journal files. */
    private fun savedSize(): String {
        val db = getDatabasePath("leaguex.db")
        val bytes = listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).sumOf { if (it.exists()) it.length() else 0L }
        val mb = (bytes + MB - 1) / MB
        return if (mb <= 1) getString(R.string.settings_offline_small) else getString(R.string.settings_offline_value, mb.toInt())
    }

    private fun confirmLogOut(waiting: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_unsent_title)
            .setMessage(resources.getQuantityString(R.plurals.settings_unsent_body, waiting, waiting))
            .setPositiveButton(R.string.settings_log_out_anyway) { _, _ -> logOut() }
            .setNeutralButton(R.string.sync_title) { _, _ -> go(SyncStatusActivity::class) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun logOut() {
        lifecycleScope.launch {
            // This phone stops hearing the account's pushes; offline, Firebase finishes that once it's back online.
            runCatching { graph.topics.clear() }
            graph.auth.logOut()
            startActivity(screen(WelcomeActivity::class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
    }

    private companion object {
        const val MB = 1024L * 1024L
    }
}
