package com.leaguex.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.data.rows.CodeRec
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.ContactRec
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
import com.leaguex.app.data.sync.OutboxDao
import com.leaguex.app.data.sync.OutboxItem
import kotlinx.serialization.json.Json

/**
 * The phone's copy of everything the person has loaded, so screens show saved data straight away and offline. It is
 * a cache of Supabase: dropping it loses nothing that has been uploaded.
 */
@Database(
    entities = [
        ProfileRec::class, ContactRec::class, CompetitionRec::class, CodeRec::class, TeamRec::class, MemberRec::class,
        EntryRec::class, FollowRec::class, MatchRec::class, LineupRec::class, EventRec::class, AnnouncementRec::class,
        NotificationRec::class, PrefsRec::class, OutboxItem::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class LocalDb : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun contacts(): ContactDao
    abstract fun people(): PeopleDao
    abstract fun competitions(): CompetitionDao
    abstract fun codes(): CodeDao
    abstract fun teams(): TeamDao
    abstract fun members(): MemberDao
    abstract fun entries(): EntryDao
    abstract fun matches(): MatchDao
    abstract fun lineups(): LineupDao
    abstract fun events(): EventDao
    abstract fun announcements(): AnnouncementDao
    abstract fun notifications(): NotificationDao
    abstract fun prefs(): PrefsDao
    abstract fun outbox(): OutboxDao

    companion object {
        fun open(context: Context): LocalDb =
            // No destructive fallback: a later schema change needs a migration, so the outbox's unsent changes survive.
            Room.databaseBuilder(context, LocalDb::class.java, "leaguex.db").build()

        /** A database that lives only in memory, for tests. */
        fun inMemory(context: Context): LocalDb =
            Room.inMemoryDatabaseBuilder(context, LocalDb::class.java).allowMainThreadQueries().build()
    }
}

/** Lists of text, such as a player's positions, are stored as JSON. */
class Converters {
    @TypeConverter
    fun fromList(value: List<String>): String = Json.encodeToString(value)

    @TypeConverter
    fun toList(value: String): List<String> = Json.decodeFromString(value)
}
