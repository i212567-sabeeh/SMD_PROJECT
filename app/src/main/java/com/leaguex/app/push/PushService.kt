package com.leaguex.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.leaguex.app.Extras
import com.leaguex.app.LeagueXApp
import com.leaguex.app.R
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.news.AnnouncementActivity
import com.leaguex.app.news.NotificationsActivity
import com.leaguex.app.screen
import kotlinx.coroutines.runBlocking

/** The notification channels a person can turn on and off in Android's settings, one per kind of push. */
object Channels {
    const val REMINDERS = "reminders"
    const val SCORES = "scores"
    const val SCHEDULE = "schedule"
    const val NEWS = "news"
    const val ACCOUNT = "account"

    private val all = listOf(
        REMINDERS to R.string.channel_reminders,
        SCORES to R.string.channel_scores,
        SCHEDULE to R.string.channel_schedule,
        NEWS to R.string.channel_news,
        ACCOUNT to R.string.channel_account,
    )

    fun create(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            all.map { (id, @StringRes name) ->
                NotificationChannel(id, context.getString(name), if (id == SCORES || id == REMINDERS) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
            },
        )
    }

    /** The channel for a push of [kind], as the database names kinds. */
    fun forKind(kind: String?): String = when (kind) {
        "reminder" -> REMINDERS
        "goal", "result" -> SCORES
        "schedule" -> SCHEDULE
        "announcement" -> NEWS
        else -> ACCOUNT
    }
}

/**
 * Receives pushes from Firebase. While the app is closed Android shows them itself; while it's open they arrive here
 * and are shown on their channel, opening the match or announcement they're about, or the notifications list.
 */
class PushService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (fromMe(data)) return
        val title = message.notification?.title ?: data["title"] ?: getString(R.string.app_name)
        val body = message.notification?.body ?: data["body"].orEmpty()
        val channel = data["channel"] ?: message.notification?.channelId ?: Channels.forKind(data["kind"])
        val target = when {
            !data["match_id"].isNullOrEmpty() -> screen(MatchActivity::class).putExtra(Extras.ID, data["match_id"])
            !data["announcement_id"].isNullOrEmpty() -> screen(AnnouncementActivity::class).putExtra(Extras.ID, data["announcement_id"])
            else -> screen(NotificationsActivity::class)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(this, target.hashCode(), target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        // Without the notification permission (Android 13+), the in-app list still has it.
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(this).notify((data["id"] ?: message.messageId ?: title).hashCode(), notification) }
        }
    }

    /**
     * Goals, results, moved matches and announcements in a league this person organizes are their own doing (only the
     * organizer records and posts), so their phone doesn't announce them back. Followers' phones still do.
     */
    private fun fromMe(data: Map<String, String>): Boolean {
        if (data["kind"] !in ORGANIZER_KINDS) return false
        val competition = data["competition_id"] ?: return false
        val graph = (application as? LeagueXApp)?.graph ?: return false
        val me = graph.auth.userId ?: return false
        return runBlocking { graph.db.competitions().get(competition) }?.organizerId == me
    }

    /** Topics don't need the token; the next topic sync uses the new one by itself. */
    override fun onNewToken(token: String) = Unit

    private companion object {
        val ORGANIZER_KINDS = setOf("goal", "result", "schedule", "announcement")
    }
}
