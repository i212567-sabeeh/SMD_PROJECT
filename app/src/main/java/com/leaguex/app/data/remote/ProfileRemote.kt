package com.leaguex.app.data.remote

import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.ProfileRec
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A change to a profile: only the fields that aren't null are changed. */
@Serializable
data class ProfileChange(
    val fullName: String? = null,
    val positions: List<String>? = null,
    val province: String? = null,
    val city: String? = null,
    val photoPath: String? = null,
) {
    /** The change as the columns Supabase stores. */
    fun columns(): JsonObject = buildJsonObject {
        fullName?.let { put("full_name", it) }
        positions?.let { list -> putJsonArray("positions") { list.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } } }
        province?.let { put("province", it) }
        city?.let { put("city", it) }
        photoPath?.let { put("photo_path", it) }
    }

    /** [profile] with this change made. */
    fun applyTo(profile: ProfileRec): ProfileRec = profile.copy(
        fullName = fullName ?: profile.fullName,
        positions = positions ?: profile.positions,
        province = province ?: profile.province,
        city = city ?: profile.city,
        photoPath = photoPath ?: profile.photoPath,
    )
}

/** Profiles and contact details on the backend. */
interface ProfileRemote {
    suspend fun profile(id: String): ProfileRec
    suspend fun update(id: String, change: ProfileChange)
    suspend fun contacts(id: String): ContactRec?
    suspend fun saveContacts(contacts: ContactRec)
}

class SupabaseProfileRemote(private val client: () -> SupabaseClient) : ProfileRemote {

    override suspend fun profile(id: String): ProfileRec =
        client().from("profiles").select { filter { eq("id", id) } }.decodeSingle()

    override suspend fun update(id: String, change: ProfileChange) {
        client().from("profiles").update(change.columns()) { filter { eq("id", id) } }
    }

    override suspend fun contacts(id: String): ContactRec? =
        client().from("profile_contacts").select { filter { eq("profile_id", id) } }.decodeSingleOrNull()

    override suspend fun saveContacts(contacts: ContactRec) {
        client().from("profile_contacts").upsert(contacts)
    }
}
