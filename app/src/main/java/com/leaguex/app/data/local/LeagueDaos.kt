package com.leaguex.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.data.rows.CodeRec
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.FollowRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.NotificationRec
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import kotlinx.coroutines.flow.Flow

@Dao
interface CompetitionDao {
    /** The competitions [userId] follows (organizers and approved squads follow theirs too). */
    @Query("SELECT c.* FROM competitions c JOIN follows f ON f.competitionId = c.id WHERE f.userId = :userId ORDER BY c.name")
    fun observeFollowed(userId: String): Flow<List<CompetitionRec>>

    @Query("SELECT * FROM competitions WHERE id = :id")
    fun observe(id: String): Flow<CompetitionRec?>

    @Query("SELECT * FROM competitions WHERE id = :id")
    suspend fun get(id: String): CompetitionRec?

    @Query("SELECT * FROM competitions")
    suspend fun all(): List<CompetitionRec>

    @Upsert
    suspend fun upsert(vararg competitions: CompetitionRec)

    @Query("SELECT * FROM follows WHERE userId = :userId")
    fun observeFollows(userId: String): Flow<List<FollowRec>>

    @Upsert
    suspend fun upsertFollows(vararg follows: FollowRec)

    @Query("DELETE FROM follows WHERE userId = :userId AND competitionId = :competitionId")
    suspend fun deleteFollow(userId: String, competitionId: String)

    @Query("DELETE FROM follows WHERE userId = :userId")
    suspend fun deleteFollowsOf(userId: String)

    @Transaction
    suspend fun replaceFollows(userId: String, follows: List<FollowRec>) {
        deleteFollowsOf(userId)
        upsertFollows(*follows.toTypedArray())
    }
}

@Dao
interface CodeDao {
    @Query("SELECT * FROM codes WHERE ownerId = :ownerId")
    fun observe(ownerId: String): Flow<CodeRec?>

    @Upsert
    suspend fun upsert(code: CodeRec)
}

@Dao
interface TeamDao {
    @Query("SELECT * FROM teams WHERE id = :id")
    fun observe(id: String): Flow<TeamRec?>

    @Query("SELECT * FROM teams WHERE id = :id")
    suspend fun get(id: String): TeamRec?

    @Query("SELECT * FROM teams WHERE id IN (:ids)")
    fun observeMany(ids: List<String>): Flow<List<TeamRec>>

    @Query("SELECT * FROM teams")
    suspend fun all(): List<TeamRec>

    @Query("SELECT * FROM teams")
    fun observeAll(): Flow<List<TeamRec>>

    /** Teams [userId] captains or has joined. */
    @Query(
        "SELECT t.* FROM teams t WHERE t.captainId = :userId OR t.id IN " +
            "(SELECT teamId FROM members WHERE playerId = :userId AND status = 'active') ORDER BY t.name",
    )
    fun observeMine(userId: String): Flow<List<TeamRec>>

    /** The teams approved in a competition. */
    @Query(
        "SELECT t.* FROM teams t JOIN entries e ON e.teamId = t.id " +
            "WHERE e.competitionId = :competitionId AND e.status = 'approved' ORDER BY t.name",
    )
    fun observeApproved(competitionId: String): Flow<List<TeamRec>>

    @Upsert
    suspend fun upsert(vararg teams: TeamRec)

    @Query("DELETE FROM teams WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface MemberDao {
    @Query("SELECT * FROM members WHERE teamId = :teamId ORDER BY status, shirtNumber")
    fun observeSquad(teamId: String): Flow<List<MemberRec>>

    @Query("SELECT * FROM members WHERE teamId IN (:teamIds) AND status = 'active'")
    fun observeSquads(teamIds: List<String>): Flow<List<MemberRec>>

    @Query("SELECT * FROM members WHERE playerId = :userId")
    fun observeMemberships(userId: String): Flow<List<MemberRec>>

    @Upsert
    suspend fun upsert(vararg members: MemberRec)

    @Query("DELETE FROM members WHERE teamId = :teamId AND playerId = :playerId")
    suspend fun delete(teamId: String, playerId: String)

    @Query("DELETE FROM members WHERE teamId = :teamId")
    suspend fun deleteSquad(teamId: String)

    @Query("DELETE FROM members WHERE playerId = :userId")
    suspend fun deleteMembershipsOf(userId: String)

    @Transaction
    suspend fun replaceSquad(teamId: String, members: List<MemberRec>) {
        deleteSquad(teamId)
        upsert(*members.toTypedArray())
    }

    @Transaction
    suspend fun replaceMemberships(userId: String, members: List<MemberRec>) {
        deleteMembershipsOf(userId)
        upsert(*members.toTypedArray())
    }
}

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries WHERE competitionId = :competitionId ORDER BY requestedAt")
    fun observe(competitionId: String): Flow<List<EntryRec>>

    @Query("SELECT * FROM entries WHERE teamId IN (:teamIds)")
    fun observeOfTeams(teamIds: List<String>): Flow<List<EntryRec>>

    @Upsert
    suspend fun upsert(vararg entries: EntryRec)

    @Query("DELETE FROM entries WHERE competitionId = :competitionId")
    suspend fun deleteFor(competitionId: String)

    @Transaction
    suspend fun replaceFor(competitionId: String, entries: List<EntryRec>) {
        deleteFor(competitionId)
        upsert(*entries.toTypedArray())
    }
}

@Dao
interface MatchDao {
    @Query("SELECT * FROM matches WHERE competitionId = :competitionId ORDER BY round, kickoffAt")
    fun observeCompetition(competitionId: String): Flow<List<MatchRec>>

    @Query("SELECT * FROM matches WHERE competitionId = :competitionId")
    suspend fun ofCompetition(competitionId: String): List<MatchRec>

    @Query("SELECT * FROM matches WHERE id = :id")
    fun observe(id: String): Flow<MatchRec?>

    @Query("SELECT * FROM matches WHERE id IN (:ids) ORDER BY kickoffAt DESC")
    fun observeMany(ids: List<String>): Flow<List<MatchRec>>

    @Query("SELECT * FROM matches WHERE id = :id")
    suspend fun get(id: String): MatchRec?

    @Query("SELECT * FROM matches WHERE homeTeamId = :teamId OR awayTeamId = :teamId ORDER BY kickoffAt")
    fun observeOfTeam(teamId: String): Flow<List<MatchRec>>

    @Upsert
    suspend fun upsert(vararg matches: MatchRec)

    @Query("DELETE FROM matches WHERE competitionId = :competitionId AND id NOT IN (:keep)")
    suspend fun deleteOthers(competitionId: String, keep: List<String>)

    /** The competition's matches as the server has them; matches with changes still to upload are kept as they are. */
    @Transaction
    suspend fun replaceCompetition(competitionId: String, matches: List<MatchRec>, pending: Set<String>) {
        deleteOthers(competitionId, matches.map { it.id } + pending)
        upsert(*matches.filter { it.id !in pending }.toTypedArray())
    }
}

@Dao
interface LineupDao {
    @Query("SELECT * FROM lineups WHERE matchId = :matchId")
    fun observe(matchId: String): Flow<List<LineupRec>>

    @Query("SELECT * FROM lineups WHERE playerId = :playerId")
    fun observeOfPlayer(playerId: String): Flow<List<LineupRec>>

    @Query("SELECT * FROM lineups WHERE matchId = :matchId")
    suspend fun of(matchId: String): List<LineupRec>

    @Query("DELETE FROM lineups WHERE matchId = :matchId")
    suspend fun deleteFor(matchId: String)

    @Upsert
    suspend fun upsert(vararg lineups: LineupRec)

    @Transaction
    suspend fun replaceFor(matchId: String, lineups: List<LineupRec>) {
        deleteFor(matchId)
        upsert(*lineups.toTypedArray())
    }
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE matchId = :matchId ORDER BY minute, addedMinute, recordedAt")
    fun observe(matchId: String): Flow<List<EventRec>>

    @Query("SELECT * FROM events WHERE matchId = :matchId")
    suspend fun of(matchId: String): List<EventRec>

    @Query("SELECT e.* FROM events e JOIN matches m ON m.id = e.matchId WHERE m.competitionId = :competitionId")
    fun observeCompetition(competitionId: String): Flow<List<EventRec>>

    @Query("SELECT * FROM events WHERE playerId = :playerId OR assistId = :playerId OR playerOnId = :playerId")
    fun observeOfPlayer(playerId: String): Flow<List<EventRec>>

    @Upsert
    suspend fun upsert(vararg events: EventRec)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM events WHERE matchId = :matchId AND id NOT IN (:keep)")
    suspend fun deleteOthers(matchId: String, keep: List<String>)

    /** The match's events as the server has them, keeping events recorded here that haven't uploaded yet. */
    @Transaction
    suspend fun replaceFor(matchId: String, events: List<EventRec>, pending: Set<String>) {
        deleteOthers(matchId, events.map { it.id } + pending)
        upsert(*events.toTypedArray())
    }
}

@Dao
interface AnnouncementDao {
    @Query("SELECT * FROM announcements WHERE competitionId = :competitionId ORDER BY createdAt DESC")
    fun observe(competitionId: String): Flow<List<AnnouncementRec>>

    @Query("SELECT * FROM announcements WHERE id = :id")
    fun observeOne(id: String): Flow<AnnouncementRec?>

    @Upsert
    suspend fun upsert(vararg announcements: AnnouncementRec)

    @Query("DELETE FROM announcements WHERE competitionId = :competitionId")
    suspend fun deleteFor(competitionId: String)

    @Transaction
    suspend fun replaceFor(competitionId: String, announcements: List<AnnouncementRec>) {
        deleteFor(competitionId)
        upsert(*announcements.toTypedArray())
    }
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<NotificationRec>>

    @Query("SELECT * FROM notifications WHERE readAt IS NOT NULL")
    suspend fun readNotifications(): List<NotificationRec>

    @Query("DELETE FROM notifications")
    suspend fun clear()

    @Upsert
    suspend fun upsert(vararg notifications: NotificationRec)

    @Query("UPDATE notifications SET readAt = :at WHERE id = :id AND readAt IS NULL")
    suspend fun markRead(id: String, at: String): Int

    @Query("UPDATE notifications SET readAt = :at WHERE userId = :userId AND readAt IS NULL")
    suspend fun markAllRead(userId: String, at: String)

    @Transaction
    suspend fun replaceAll(notifications: List<NotificationRec>) {
        clear()
        upsert(*notifications.toTypedArray())
    }
}

@Dao
interface PrefsDao {
    @Query("SELECT * FROM prefs WHERE userId = :userId")
    fun observe(userId: String): Flow<PrefsRec?>

    @Upsert
    suspend fun upsert(prefs: PrefsRec)
}

@Dao
interface PeopleDao {
    @Query("SELECT * FROM profiles WHERE id IN (:ids)")
    fun observeMany(ids: List<String>): Flow<List<ProfileRec>>

    @Query("SELECT * FROM profiles")
    suspend fun all(): List<ProfileRec>

    @Upsert
    suspend fun upsert(vararg profiles: ProfileRec)
}
