package com.leaguex.app.data.repo

import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.sync.OutboxItem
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
    private val requestSync: () -> Unit = {},
) {
    fun observe(id: String): Flow<ProfileRec?> = db.profiles().observe(id)

    fun observeContacts(id: String): Flow<ContactRec?> = db.contacts().observe(id)

    suspend fun refresh(id: String): Outcome<ProfileRec> = attempt(connectivity) {
        remote.profile(id).also { db.profiles().upsert(it) }
    }

    suspend fun refreshContacts(id: String): Outcome<ContactRec?> = attempt(connectivity) {
        remote.contacts(id)?.also { db.contacts().upsert(it) }
    }

    /**
     * Changes the signed-in person's profile. Online it goes to the backend first (a refusal changes nothing); with no
     * connection it is saved on the phone and uploads later. [label] and [detail] describe it on Sync status.
     */
    suspend fun updateMe(change: ProfileChange, label: String = "Profile", detail: String = ""): Outcome<Unit> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        val sent = attempt(connectivity) { remote.update(me, change) }
        if (sent is Outcome.Failed && sent.failure != Failure.OFFLINE) return sent
        db.profiles().upsert(change.applyTo(db.profiles().get(me) ?: ProfileRec(me)))
        if (sent is Outcome.Failed) queue(OutboxItem(kind = OutboxItem.PROFILE, payload = Backend.json.encodeToString(change), label = label, detail = detail, entityId = me))
        return Outcome.Ok(Unit)
    }

    /** Saves the signed-in person's phone number (blank removes it), the same way as [updateMe]. */
    suspend fun saveMyPhone(phone: String, label: String = "Phone number", detail: String = ""): Outcome<Unit> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        val known = db.contacts().get(me) ?: (attempt(connectivity) { remote.contacts(me) } as? Outcome.Ok)?.value
        val contacts = (known ?: ContactRec(me)).copy(phone = phone.trim().ifEmpty { null })
        val sent = attempt(connectivity) { remote.saveContacts(contacts) }
        if (sent is Outcome.Failed && sent.failure != Failure.OFFLINE) return sent
        db.contacts().upsert(contacts)
        if (sent is Outcome.Failed) queue(OutboxItem(kind = OutboxItem.CONTACTS, payload = Backend.json.encodeToString(contacts), label = label, detail = detail, entityId = me))
        return Outcome.Ok(Unit)
    }

    /** Only the latest waiting change of a kind matters: it replaces any older one. */
    private suspend fun queue(item: OutboxItem) {
        db.outbox().deleteSupersededOf(item.kind, item.entityId.orEmpty())
        db.outbox().upsert(item)
        requestSync()
    }
}
