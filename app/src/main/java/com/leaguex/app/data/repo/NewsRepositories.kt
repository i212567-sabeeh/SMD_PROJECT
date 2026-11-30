package com.leaguex.app.data.repo

import androidx.room.withTransaction
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.data.rows.NotificationRec
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.sync.OutboxItem
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A competition's announcements. Posting one is the organizer's; the database then tells followers (or only the
 * captains, by [AnnouncementRec.audience]) in the app and, when [AnnouncementRec.sendPush], by push.
 */
class AnnouncementRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
) {
    fun observe(competitionId: String): Flow<List<AnnouncementRec>> = db.announcements().observe(competitionId)

    fun observeLatest(competitionId: String): Flow<AnnouncementRec?> = observe(competitionId).map { it.firstOrNull() }

    fun observeOne(id: String): Flow<AnnouncementRec?> = db.announcements().observeOne(id)

    suspend fun refresh(competitionId: String): Outcome<Unit> = attempt(connectivity) {
        db.announcements().replaceFor(competitionId, remote.announcements(competitionId))
    }

    /** Loads one announcement (opened from a notification, say) that the phone may not have saved yet. */
    suspend fun refreshOne(id: String): Outcome<Unit> = attempt(connectivity) {
        db.announcements().upsert(remote.announcement(id) ?: throw NoSuchElementException(id))
    }

    /** Posts [title] and [body] (both needed) to [audience], with a push when [push]. */
    suspend fun post(competitionId: String, title: String, body: String, audience: String, push: Boolean): Outcome<AnnouncementRec> {
        if (auth.userId == null) return Outcome.Failed(Failure.NOT_SIGNED_IN)
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) {
            remote.postAnnouncement(
                buildJsonObject {
                    put("competition_id", competitionId)
                    put("title", cleanTitle)
                    put("body", cleanBody)
                    put("audience", audience)
                    put("send_push", push)
                },
            ).also { db.announcements().upsert(it) }
        }
    }
}

/**
 * The signed-in person's notifications (the database writes them: goals, results, moved matches, announcements,
 * entry requests and decisions, invites) and which kinds they want.
 */
class NotificationRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
    private val onQueued: () -> Unit = {},
) {
    fun observe(): Flow<List<NotificationRec>> = db.notifications().observeAll()

    fun observeUnread(): Flow<Int> = observe().map { list -> list.count { it.readAt == null } }

    suspend fun refresh(): Outcome<Unit> = attempt(connectivity) {
        val latest = remote.notifications()
        db.withTransaction {
            val localReadTimes = db.notifications().readNotifications().associate { it.id to it.readAt }
            db.notifications().replaceAll(latest.map { note -> note.copy(readAt = note.readAt ?: localReadTimes[note.id]) })
        }
    }

    /** Read on the phone at once; the backend is told when it can be. */
    suspend fun markRead(id: String, label: String, detail: String) {
        if (auth.userId == null) return
        val now = Instant.now().toString()
        val queued = db.withTransaction {
            val changed = db.notifications().markRead(id, now) != 0
            if (changed) {
                db.outbox().upsert(OutboxItem(kind = OutboxItem.NOTIFICATION_READ, payload = now, label = label, detail = detail, entityId = id))
            }
            changed
        }
        if (queued) onQueued()
    }

    suspend fun markAllRead(label: String) {
        val userId = auth.userId ?: return
        val now = Instant.now().toString()
        db.withTransaction {
            db.notifications().markAllRead(userId, now)
            db.outbox().upsert(OutboxItem(kind = OutboxItem.NOTIFICATIONS_READ, payload = now, label = label, detail = "", entityId = userId))
        }
        onQueued()
    }

    fun observePrefs(): Flow<PrefsRec?> = db.prefs().observe(auth.userId.orEmpty())

    suspend fun refreshPrefs(): Outcome<Unit> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) { db.prefs().upsert(remote.prefs(me) ?: PrefsRec(me)) }
    }

    /** Saves which kinds of notification the person wants; a refusal puts the switches back. */
    suspend fun savePrefs(prefs: PrefsRec): Outcome<Unit> {
        val before = db.prefs().observe(prefs.userId).firstOrNull()
        db.prefs().upsert(prefs)
        val saved = attempt(connectivity) { remote.savePrefs(prefs) }
        if (saved is Outcome.Failed) db.prefs().upsert(before ?: PrefsRec(prefs.userId))
        return saved
    }
}
