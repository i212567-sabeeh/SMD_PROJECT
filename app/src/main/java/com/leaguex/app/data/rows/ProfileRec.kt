package com.leaguex.app.data.rows

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A person's public profile: the `profiles` table in Supabase and its copy on the phone. Contact details are kept
 * apart, in [ContactRec], because only the person, their captains and their organizers may read them.
 */
@Serializable
@Entity(tableName = "profiles")
data class ProfileRec(
    @PrimaryKey val id: String,
    @SerialName("full_name") val fullName: String = "",
    val positions: List<String> = emptyList(),
    val province: String? = null,
    val city: String? = null,
    @SerialName("photo_path") val photoPath: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)
