package com.leaguex.app.data.repo

import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.remote.ProfileRemote
import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.ProfileRec
import kotlinx.coroutines.flow.Flow

/** Profiles and contact details: shown from the phone's copy, refreshed from the backend. */
class ProfileRepository(
    private val remote: ProfileRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
) {
    fun observe(id: String): Flow<ProfileRec?> = db.profiles().observe(id)

    fun observeContacts(id: String): Flow<ContactRec?> = db.contacts().observe(id)

    suspend fun refresh(id: String): Outcome<ProfileRec> = attempt(connectivity) {
        remote.profile(id).also { db.profiles().upsert(it) }
    }

    suspend fun refreshContacts(id: String): Outcome<ContactRec?> = attempt(connectivity) {
        remote.contacts(id)?.also { db.contacts().upsert(it) }
    }

    /** Changes the signed-in person's profile on the backend, then on the phone. */
    suspend fun updateMe(change: ProfileChange): Outcome<Unit> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            remote.update(me, change)
            db.profiles().upsert(change.applyTo(db.profiles().get(me) ?: ProfileRec(me)))
        }
    }

    /** Saves the signed-in person's phone number (blank removes it). */
    suspend fun saveMyPhone(phone: String): Outcome<Unit> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            val contacts = (db.contacts().get(me) ?: remote.contacts(me) ?: ContactRec(me)).copy(phone = phone.trim().ifEmpty { null })
            remote.saveContacts(contacts)
            db.contacts().upsert(contacts)
        }
    }
}
