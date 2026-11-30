package com.leaguex.app.data.sync

import com.leaguex.app.data.Failure
import com.leaguex.app.data.classify
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.remote.AuthRemote
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.remote.ProfileRemote
import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.statusOf
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.jsonObject

/** How an upload run ended: everything that could go has gone, or the connection or session needs another try. */
enum class SyncRun { DONE, RETRY_LATER }

/** Uploads one kind of waiting change; photos plug in here (Task 9). */
fun interface Uploader {
    suspend fun upload(item: OutboxItem)
}

/**
 * Uploads the changes waiting on the phone, oldest first. Each that reaches the backend leaves the outbox. A lost
 * connection or a server error stops the run to try again later; an expired session is refreshed and the run tries
 * again later with nothing marked failed; a refusal (not allowed, invalid) marks that change failed for the person to
 * retry from Sync status, and the run carries on with the rest.
 */
class SyncProcessor(
    private val db: LocalDb,
    private val league: LeagueRemote,
    private val profiles: ProfileRemote,
    private val auth: AuthRemote,
    private val others: Map<String, Uploader> = emptyMap(),
) {
    suspend fun runOnce(): SyncRun {
        val tried = mutableSetOf<String>()
        while (true) {
            // Looked up afresh each time, so changes queued during the run go too.
            val item = db.outbox().pending().firstOrNull { it.id !in tried } ?: return SyncRun.DONE
            tried += item.id
            try {
                upload(item)
                db.outbox().delete(item.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val status = statusOf(e)
                when {
                    classify(e) == Failure.OFFLINE || (status != null && status >= 500) -> {
                        db.outbox().recordFailure(item.id, OutboxItem.PENDING, e.message)
                        return SyncRun.RETRY_LATER
                    }
                    status == 401 -> {
                        runCatching { auth.refreshSession() }
                        return SyncRun.RETRY_LATER
                    }
                    // Removing an event that's already gone is done.
                    item.kind == OutboxItem.EVENT_DELETE && classify(e) == Failure.NOT_FOUND -> db.outbox().delete(item.id)
                    else -> db.outbox().recordFailure(item.id, OutboxItem.FAILED, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private suspend fun upload(item: OutboxItem) {
        val json = Backend.json
        when (item.kind) {
            OutboxItem.EVENT_INSERT -> league.insertEvent(json.decodeFromString<EventRec>(item.payload))
            OutboxItem.EVENT_DELETE -> league.deleteEvent(item.payload)
            OutboxItem.MATCH_STATE -> league.updateMatch(requireNotNull(item.matchId), json.parseToJsonElement(item.payload).jsonObject)
            OutboxItem.LINEUPS -> league.saveLineups(requireNotNull(item.matchId), json.decodeFromString<List<LineupRec>>(item.payload))
            OutboxItem.NOTIFICATION_READ -> league.markRead(requireNotNull(item.entityId), item.payload)
            OutboxItem.NOTIFICATIONS_READ -> league.markAllRead(requireNotNull(item.entityId), item.payload)
            OutboxItem.PROFILE -> profiles.update(requireNotNull(item.entityId), json.decodeFromString<ProfileChange>(item.payload))
            OutboxItem.CONTACTS -> {
                // Only the phone number was changed here; the rest stays as the backend has it.
                val changed = json.decodeFromString<ContactRec>(item.payload)
                profiles.saveContacts((profiles.contacts(changed.profileId) ?: changed).copy(phone = changed.phone))
            }
            else -> others[item.kind]?.upload(item) ?: error("Nothing uploads ${item.kind}")
        }
    }
}
