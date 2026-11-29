package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.AuthRemote
import com.leaguex.app.data.remote.AuthRemoteException
import com.leaguex.app.data.remote.SessionState
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.remote.ProfileRemote
import com.leaguex.app.data.remote.Remotes
import com.leaguex.app.data.rows.ContactRec
import com.leaguex.app.data.rows.ProfileRec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The application every Robolectric test runs in (robolectric.properties): the real app with an in-memory database,
 * a connectivity switch and fake servers, so no test reaches the internet.
 */
class TestApp : LeagueXApp() {
    override fun createGraph(): AppGraph = TestGraph.make(this)
}

object TestGraph {
    fun make(context: Context, connectivity: FakeConnectivity = FakeConnectivity()): AppGraph =
        AppGraph(context, connectivity, LocalDb.inMemory(context), FakeRemotes())
}

/** The fake servers of the running test app, to set up what they answer. */
val AppGraph.fakes: FakeRemotes get() = remotes as FakeRemotes

/** Online or offline, as a test sets it. */
class FakeConnectivity(online: Boolean = true) : Connectivity {
    val state = MutableStateFlow(online)
    override val online: StateFlow<Boolean> = state
}

/** The fake servers, one per area. */
class FakeRemotes : Remotes {
    override val auth = FakeAuthRemote()
    override val profiles = FakeProfileRemote()
    override val league = FakeLeagueRemote()
}

/** Accounts: records each call, signs in on success, and throws [failWith]'s Supabase error code when set. */
class FakeAuthRemote : AuthRemote {
    var signedInAs: String? = null
    var failWith: String? = null
    val calls = mutableListOf<String>()

    private fun record(call: String) {
        calls += call
        failWith?.let { throw AuthRemoteException(it) }
    }

    override suspend fun currentUserId(): String? = signedInAs
    override fun userIdNow(): String? = signedInAs
    override suspend fun signUp(name: String, email: String, password: String) = record("signUp $name $email")
    override suspend fun confirmSignUp(email: String, code: String) {
        record("confirmSignUp $email $code")
        signedInAs = "user-$email"
    }
    override suspend fun resendSignUpCode(email: String) = record("resend $email")
    override suspend fun logIn(email: String, password: String) {
        record("logIn $email")
        signedInAs = "user-$email"
    }
    override suspend fun sendPasswordReset(email: String) = record("sendReset $email")
    override suspend fun resetPassword(email: String, code: String, newPassword: String) {
        record("resetPassword $email $code")
        signedInAs = "user-$email"
    }
    override suspend fun logOut() {
        record("logOut")
        signedInAs = null
    }

    var refreshes = 0
    override suspend fun refreshSession() {
        refreshes++
    }

    override suspend fun accessToken(): String? = signedInAs?.let { "token-$it" }

    /** What the client reports about its session; by default it follows [signedInAs]. */
    var state: SessionState? = null
    override suspend fun sessionState(): SessionState = state ?: if (signedInAs != null) SessionState.SIGNED_IN else SessionState.SIGNED_OUT
}

/** Profiles kept in memory. */
class FakeProfileRemote : ProfileRemote {
    val profiles = mutableMapOf<String, ProfileRec>()
    val contacts = mutableMapOf<String, ContactRec>()
    val calls = mutableListOf<String>()

    override suspend fun profile(id: String): ProfileRec = profiles[id] ?: throw NoSuchElementException(id)
    override suspend fun update(id: String, change: ProfileChange) {
        calls += "update $id"
        val old = profiles[id] ?: ProfileRec(id)
        profiles[id] = old.copy(
            fullName = change.fullName ?: old.fullName,
            positions = change.positions ?: old.positions,
            province = change.province ?: old.province,
            city = change.city ?: old.city,
            photoPath = change.photoPath ?: old.photoPath,
        )
    }
    override suspend fun contacts(id: String): ContactRec? = contacts[id]
    override suspend fun saveContacts(contacts: ContactRec) {
        calls += "contacts ${contacts.profileId}"
        this.contacts[contacts.profileId] = contacts
    }
}
