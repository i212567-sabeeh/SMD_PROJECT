package com.leaguex.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.ProfileRec
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles WHERE id = :id")
    fun observe(id: String): Flow<ProfileRec?>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun get(id: String): ProfileRec?

    @Upsert
    suspend fun upsert(vararg profiles: ProfileRec)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts WHERE profileId = :id")
    fun observe(id: String): Flow<ContactRec?>

    @Query("SELECT * FROM contacts WHERE profileId = :id")
    suspend fun get(id: String): ContactRec?

    @Upsert
    suspend fun upsert(vararg contacts: ContactRec)
}
