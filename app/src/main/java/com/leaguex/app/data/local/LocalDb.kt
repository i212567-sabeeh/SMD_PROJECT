package com.leaguex.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.ProfileRec
import kotlinx.serialization.json.Json

/**
 * The phone's copy of everything the person has loaded, so screens show saved data straight away and offline. It is
 * a cache of Supabase: dropping it loses nothing that has been uploaded.
 */
@Database(entities = [ProfileRec::class, ContactRec::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class LocalDb : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun contacts(): ContactDao

    companion object {
        fun open(context: Context): LocalDb =
            Room.databaseBuilder(context, LocalDb::class.java, "leaguex.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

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
