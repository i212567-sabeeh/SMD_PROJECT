package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeAuthRemote
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.remote.SessionState
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.repo.PrefsSessionStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SessionTest: the phone remembers who is signed in. The Supabase client only knows once its saved session has loaded,
 * and offline it forgets once the hour-long token has expired; neither may lock the person out of what's saved here.
 */
@RunWith(AndroidJUnit4::class)
class SessionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val remote = FakeAuthRemote()
    private val connectivity = FakeConnectivity()
    private val db = LocalDb.inMemory(context)
    private fun repo() = AuthRepository(remote, db, connectivity, PrefsSessionStore(context))

    @Test
    fun anExpiredSessionOfflineStillOpensTheApp() = runTest {
        assertEquals(AuthOutcome.Ok, repo().logIn("zain@example.com", "pass1234"))
        // A later launch, offline, after the token expired: the client can't refresh, so it knows no one.
        connectivity.state.value = false
        remote.signedInAs = null
        remote.state = SessionState.UNKNOWN
        val later = repo()
        assertTrue("Splash goes to Home", later.hasSession())
        assertEquals("user-zain@example.com", later.userId)
    }

    @Test
    fun aRestoredScreenKnowsWhoIsSignedInBeforeTheSessionLoads() = runTest {
        repo().logIn("zain@example.com", "pass1234")
        // Process death, then Android restores a screen without Splash: the client is still loading its session.
        remote.signedInAs = null
        remote.state = SessionState.UNKNOWN
        assertEquals("user-zain@example.com", repo().userId)
    }

    @Test
    fun aSessionTheServerEndedSignsOutWhenOnline() = runTest {
        repo().logIn("zain@example.com", "pass1234")
        remote.signedInAs = null
        remote.state = SessionState.SIGNED_OUT
        val later = repo()
        assertFalse("Splash goes to Welcome", later.hasSession())
        assertNull(later.userId)
    }

    @Test
    fun logOutForgetsTheAccount() = runTest {
        val repo = repo()
        repo.logIn("zain@example.com", "pass1234")
        repo.logOut()
        assertNull(repo().userId)
        assertFalse(repo().hasSession())
    }
}
