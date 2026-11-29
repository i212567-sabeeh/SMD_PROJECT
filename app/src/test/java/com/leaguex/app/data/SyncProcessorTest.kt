package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeAuthRemote
import com.leaguex.app.FakeLeagueRemote
import com.leaguex.app.FakeProfileRemote
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.data.sync.SyncProcessor
import com.leaguex.app.data.sync.SyncRun
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** SyncProcessorTest: what happens to each waiting change when the phone uploads, against fake servers. */
@RunWith(AndroidJUnit4::class)
class SyncProcessorTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = LocalDb.inMemory(context)
    private val league = FakeLeagueRemote()
    private val profiles = FakeProfileRemote()
    private val auth = FakeAuthRemote().apply { signedInAs = "me" }
    private val sync = SyncProcessor(db, league, profiles, auth)

    private fun event(id: String) = EventRec(id, "m1", EventRec.GOAL, "t1", "p1", minute = 3, recordedAt = "2026-11-30T14:00:00Z")

    private suspend fun queueEvent(id: String, at: Long, itemId: String = "item-$id-$at") =
        db.outbox().upsert(OutboxItem(itemId, OutboxItem.EVENT_INSERT, Backend.json.encodeToString(event(id)), "Goal", "MAR vs RAW", "m1", id, at))

    private suspend fun items() = db.outbox().observe().first()

    @Test
    fun uploadsOldestFirst() = runTest {
        queueEvent("e2", at = 2)
        queueEvent("e1", at = 1)
        assertEquals(SyncRun.DONE, sync.runOnce())
        assertEquals(listOf("e1", "e2"), league.eventUploads)
        assertTrue(items().isEmpty())
    }

    @Test
    fun duplicateEventIsNotUploadedTwice() = runTest {
        queueEvent("e1", at = 1)
        queueEvent("e1", at = 2)
        assertEquals(SyncRun.DONE, sync.runOnce())
        assertEquals(setOf("e1"), league.events.keys)
        assertTrue(items().isEmpty())
    }

    @Test
    fun ioErrorKeepsItemsAndRetries() = runTest {
        queueEvent("e1", at = 1)
        league.failure = IOException("no route to host")
        assertEquals(SyncRun.RETRY_LATER, sync.runOnce())
        val kept = items().single()
        assertEquals(OutboxItem.PENDING, kept.state)
        assertEquals(1, kept.attempts)
        league.failure = null
        assertEquals(SyncRun.DONE, sync.runOnce())
        assertEquals(setOf("e1"), league.events.keys)
    }

    @Test
    fun unauthorisedKeepsItemPending() = runTest {
        queueEvent("e1", at = 1)
        league.failure = BackendRefusal(401, message = "JWT expired")
        assertEquals(SyncRun.RETRY_LATER, sync.runOnce())
        assertEquals(OutboxItem.PENDING, items().single().state)
        assertEquals("the session was refreshed", 1, auth.refreshes)
        league.failure = null
        assertEquals(SyncRun.DONE, sync.runOnce())
        assertTrue(items().isEmpty())
    }

    @Test
    fun forbiddenMarksFailedAndContinues() = runTest {
        queueEvent("e1", at = 1)
        db.outbox().upsert(OutboxItem("p", OutboxItem.PROFILE, Backend.json.encodeToString(ProfileChange(fullName = "Zain Abbas")), "Profile", "Zain Abbas", entityId = "me", createdAt = 2))
        league.failure = BackendRefusal(403, "42501", "new row violates row-level security policy")
        assertEquals(SyncRun.DONE, sync.runOnce())
        val failed = items().single()
        assertEquals(OutboxItem.FAILED, failed.state)
        assertNotNull(failed.lastError)
        assertEquals("the profile still uploaded", "Zain Abbas", profiles.profiles["me"]?.fullName)
    }

    @Test
    fun retryMakesFailedPendingAgain() = runTest {
        queueEvent("e1", at = 1)
        league.failure = BackendRefusal(403, "42501")
        sync.runOnce()
        val failed = items().single()
        assertEquals(OutboxItem.FAILED, failed.state)
        db.outbox().retry(failed.id)
        val again = items().single()
        assertEquals(OutboxItem.PENDING, again.state)
        assertNull(again.lastError)
        league.failure = null
        assertEquals(SyncRun.DONE, sync.runOnce())
        assertTrue(items().isEmpty())
    }
}
