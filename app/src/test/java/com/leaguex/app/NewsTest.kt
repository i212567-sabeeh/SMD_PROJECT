package com.leaguex.app

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.repo.AnnouncementRepository
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.data.rows.NotificationRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.league.MatchActivity
import com.leaguex.app.news.NotificationsActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** AnnouncementRepositoryTest: what an organizer posts is checked, sent, and kept on the phone. */
@RunWith(AndroidJUnit4::class)
class AnnouncementRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = LocalDb.inMemory(context)
    private val connectivity = FakeConnectivity()
    private val remote = FakeLeagueRemote().apply { me = "organizer" }
    private val auth = AuthRepository(FakeAuthRemote().apply { signedInAs = "organizer" }, db, connectivity)
    private val announcements = AnnouncementRepository(remote, db, connectivity, auth)

    @Test
    fun aBlankTitleIsInvalidAndNothingIsSent() = runTest {
        val result = announcements.post("c1", "   ", "Court 2 is closed.", AnnouncementRec.AUDIENCE_EVERYONE, push = true)
        assertEquals(Failure.INVALID, (result as Outcome.Failed).failure)
        assertTrue(remote.announcements.isEmpty())
    }

    @Test
    fun postStoresTheReturnedRow() = runTest {
        val posted = (announcements.post("c1", " Matchday 6 moves to Court 1 ", "Court 2 is closed.", AnnouncementRec.AUDIENCE_CAPTAINS, push = true) as Outcome.Ok<AnnouncementRec>).value
        assertEquals("Matchday 6 moves to Court 1", posted.title)
        assertEquals(AnnouncementRec.AUDIENCE_CAPTAINS, posted.audience)
        assertTrue(posted.sendPush)
        assertEquals(listOf(posted), db.announcements().observe("c1").first())
    }
}

/** NotificationsTest: an unread notification is marked; tapping it marks it read and opens what it's about. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class NotificationsTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun tappingAnUnreadNotificationReadsItAndOpensTheMatch() {
        app.graph.fakes.auth.signedInAs = "me"
        val league = app.graph.fakes.league
        league.me = "me"
        league.notifications += NotificationRec("n1", "me", "goal", "MAR 1–0 RAW", "Goal", competitionId = "c1", matchId = "m1", createdAt = "2026-11-30T14:06:00+05:00")
        val screen = FlowHarness.open(app.screen(NotificationsActivity::class))
        val list = screen.findViewById<RecyclerView>(R.id.fresh)
        assertTrue("the unread notification shows", TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains("MAR 1–0 RAW") })
        val row = list.getChildAt(0)
        assertNotNull(row)
        assertEquals("the unread mark shows", View.VISIBLE, row.findViewById<View>(R.id.unreadDot).visibility)

        row.performClick()
        assertTrue("it is read", TestViews.waitFor { runBlocking { app.graph.db.notifications().observeAll().first() }.single().readAt != null })
        runBlocking { app.graph.sync.runOnce() }
        assertTrue("and on the backend", league.notifications.single().readAt != null)
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(MatchActivity::class.java.name, opened?.component?.className)
        assertEquals("m1", opened?.getStringExtra(Extras.ID))
    }

    @Test
    fun offlineReadsSurviveRefreshAndLeaveNewNotificationsUnread() = runBlocking {
        val graph = app.graph
        graph.fakes.auth.signedInAs = "me"
        val league = graph.fakes.league
        val connectivity = graph.connectivity as FakeConnectivity
        val saved = java.time.Instant.now().minusSeconds(60).toString()
        val first = NotificationRec("n1", "me", "goal", "Goal", "Scored", createdAt = saved)
        val second = first.copy(id = "n2")
        league.notifications += listOf(first, second)
        graph.notifications.refresh()
        connectivity.state.value = false
        graph.notifications.markRead("n1", "Mark notification read", "Goal")
        graph.notifications.markAllRead("Mark all read")
        assertTrue(league.notifications.all { it.readAt == null })
        val bulkRead = graph.db.outbox().ofKind(OutboxItem.NOTIFICATIONS_READ).single()
        assertEquals("me", bulkRead.entityId)

        val late = first.copy(id = "n3", createdAt = java.time.Instant.now().plusSeconds(60).toString())
        league.notifications += late
        connectivity.state.value = true
        graph.notifications.refresh()
        assertEquals(setOf("n1", "n2"), graph.notifications.observe().first().filter { it.readAt != null }.map { it.id }.toSet())
        graph.sync.runOnce()
        graph.notifications.refresh()
        assertEquals(setOf("n1", "n2"), league.notifications.filter { it.readAt != null }.map { it.id }.toSet())
        assertEquals("n3", graph.notifications.observe().first().single { it.readAt == null }.id)
    }
}

/** An announcement opened from a notification loads from the backend when the phone hasn't saved it yet. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class AnnouncementPageTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun anAnnouncementNotSavedYetLoadsFromTheBackend() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.announcements += AnnouncementRec("a1", "c1", "Matchday 6 moves to Court 1", "Court 2 is closed for maintenance.", authorId = "org", createdAt = "2026-11-30T10:00:00+05:00")
        val screen = FlowHarness.open(app.screen(com.leaguex.app.news.AnnouncementActivity::class).putExtra(Extras.ID, "a1"))
        assertTrue("the announcement loads", TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains("Matchday 6 moves to Court 1") })
        val shown = TestViews.textOf(screen.window.decorView)
        assertTrue(shown, shown.contains("Court 2 is closed for maintenance."))
        assertTrue("no sample text: $shown", !shown.contains("F-9"))
    }
}

