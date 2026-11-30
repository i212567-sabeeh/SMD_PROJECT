package com.leaguex.app.data.sync

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * A change made on the phone that the backend hasn't received yet: what it is ([kind] and its JSON [payload]), how
 * Sync status describes it ([label], [detail]), and how its uploads have gone. Each has its own id, so uploading it
 * again is ignored (match events keep their own ids too).
 */
@Entity(tableName = "outbox")
data class OutboxItem(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val payload: String,
    val label: String,
    val detail: String,
    val matchId: String? = null,
    /** The event (or other row) this change is about, so a refresh doesn't drop it before it uploads. */
    val entityId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val state: String = PENDING,
    val lastError: String? = null,
) {
    companion object {
        const val PENDING = "pending"
        const val FAILED = "failed"

        const val EVENT_INSERT = "event_insert"
        const val EVENT_DELETE = "event_delete"
        const val MATCH_STATE = "match_state"
        const val LINEUPS = "lineups"
        const val PROFILE = "profile"
        const val CONTACTS = "contacts"
        const val PHOTO = "photo"
        const val NOTIFICATION_READ = "notification_read"
        const val NOTIFICATIONS_READ = "notifications_read"
    }
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY createdAt")
    fun observe(): Flow<List<OutboxItem>>

    @Query("SELECT * FROM outbox WHERE state = 'pending' ORDER BY createdAt")
    suspend fun pending(): List<OutboxItem>

    @Query("SELECT entityId FROM outbox WHERE entityId IS NOT NULL")
    suspend fun entityIds(): List<String>

    @Query("SELECT matchId FROM outbox WHERE matchId IS NOT NULL")
    suspend fun matchIds(): List<String>

    @Upsert
    suspend fun upsert(item: OutboxItem)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE outbox SET attempts = attempts + 1, state = :state, lastError = :error WHERE id = :id")
    suspend fun recordFailure(id: String, state: String, error: String?)

    @Query("SELECT matchId FROM outbox WHERE kind = :kind AND matchId IS NOT NULL")
    suspend fun matchIdsOfKind(kind: String): List<String>

    @Query("DELETE FROM outbox WHERE kind = :kind AND matchId = :matchId")
    suspend fun deleteChangesForMatch(kind: String, matchId: String)

    /** Drops waiting changes of [kind] for [matchId] that a newer one replaces (only the latest clock state matters). */
    @Query("DELETE FROM outbox WHERE kind = :kind AND matchId = :matchId AND state = 'pending'")
    suspend fun deleteSuperseded(kind: String, matchId: String)

    /** Drops a waiting change of [kind] about [entityId] that a newer one replaces (a profile edited twice offline). */
    @Query("DELETE FROM outbox WHERE kind = :kind AND entityId = :entityId AND state = 'pending'")
    suspend fun deleteSupersededOf(kind: String, entityId: String)

    @Query("SELECT * FROM outbox WHERE kind = :kind ORDER BY createdAt")
    suspend fun ofKind(kind: String): List<OutboxItem>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeCount(): Flow<Int>

    /** Events removed here whose delete hasn't uploaded yet: a refresh mustn't bring them back. */
    @Query("SELECT entityId FROM outbox WHERE kind = 'event_delete' AND entityId IS NOT NULL")
    suspend fun removingEventIds(): List<String>

    @Query("DELETE FROM outbox WHERE kind = 'event_insert' AND entityId = :eventId")
    suspend fun deleteEventInsert(eventId: String): Int

    @Query("UPDATE outbox SET state = 'pending', lastError = NULL WHERE id = :id")
    suspend fun retry(id: String)

    @Query("UPDATE outbox SET state = 'pending', lastError = NULL")
    suspend fun retryAll()
}
