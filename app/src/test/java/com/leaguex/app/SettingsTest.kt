package com.leaguex.app

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.across.SettingsActivity
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.push.TopicClient
import com.leaguex.app.push.TopicSync
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** SettingsTest: logging out never quietly loses unsent changes or hangs offline, and the rows show real values. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class SettingsTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun signIn() {
        app.graph.fakes.auth.signedInAs = "me"
    }

    private fun valueOf(screen: SettingsActivity, row: Int) = screen.findViewById<View>(row).findViewById<TextView>(R.id.value).text.toString()

    @Test
    fun loggingOutWithUnsentChangesAsksFirst() {
        runBlocking { app.graph.db.outbox().upsert(OutboxItem(kind = OutboxItem.EVENT_INSERT, payload = "{}", label = "Goal", detail = "MAR vs RAW")) }
        val screen = FlowHarness.open(app.screen(SettingsActivity::class)) as SettingsActivity
        screen.findViewById<View>(R.id.logOut).performClick()
        assertTrue("a warning shows", TestViews.waitFor { ShadowDialog.getLatestDialog()?.isShowing == true })
        assertEquals("still signed in", "me", app.graph.auth.userId)
        assertEquals("the change still waits", 1, runBlocking { app.graph.db.outbox().observe().first() }.size)
    }

    @Test
    fun theRowsShowRealValues() {
        // Scores are off on the account (the screen refreshes them from the backend).
        app.graph.fakes.league.prefs = PrefsRec("me", scores = false)
        runBlocking { app.graph.db.prefs().upsert(PrefsRec("me", scores = false)) }
        val screen = FlowHarness.open(app.screen(SettingsActivity::class)) as SettingsActivity
        assertTrue("no made-up storage size", TestViews.waitFor { !valueOf(screen, R.id.offlineStorage).contains("48") && valueOf(screen, R.id.offlineStorage).isNotEmpty() })
        assertTrue("the notifications line follows the settings", TestViews.waitFor { !valueOf(screen, R.id.notifications).contains("scores", ignoreCase = true) })
        assertFalse("Help has nowhere to go yet, so it isn't offered", screen.findViewById<View>(R.id.help).isVisible)
    }
}

/** Logging out offline: Firebase can't confirm unsubscribing without a connection, so the wait is cut short. */
@RunWith(AndroidJUnit4::class)
class TopicClearTest {
    @Test
    fun clearingTopicsDoesNotWaitForever() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = context.getSharedPreferences("topics-clear", Context.MODE_PRIVATE)
        store.edit().putStringSet("topics", setOf("u_me")).apply()
        val offline = object : TopicClient {
            override suspend fun subscribe(topic: String) = awaitCancellation()
            override suspend fun unsubscribe(topic: String) = awaitCancellation()
        }
        val finished = TopicSync(offline, store).clear(timeoutMillis = 2_000)
        assertNotNull(finished)
        assertFalse("it gave up waiting", finished)
    }
}
