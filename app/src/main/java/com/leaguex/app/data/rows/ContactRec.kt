package com.leaguex.app.data.rows

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A person's contact details (`profile_contacts`): readable by them, their captains and their organizers only. */
@Serializable
@Entity(tableName = "contacts")
data class ContactRec(
    @PrimaryKey @SerialName("profile_id") val profileId: String,
    val phone: String? = null,
    val email: String? = null,
)
