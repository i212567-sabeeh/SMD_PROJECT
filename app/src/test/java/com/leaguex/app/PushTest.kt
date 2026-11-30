package com.leaguex.app

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.messaging.RemoteMessage
import com.leaguex.app.push.Channels
import com.leaguex.app.push.PushKind
import com.leaguex.app.push.PushService
import com.leaguex.app.push.TopicClient
import com.leaguex.app.push.TopicSync
import com.leaguex.app.push.Topics
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** TopicsTest: push topic names, which FCM only accepts from a small alphabet. */
class TopicsTest {
    @Test
    fun namesFollowThePattern() {
        assertEquals("c_ab-1_scores", Topics.competition("ab-1", PushKind.SCORES))
        assertEquals("u_9f1c", Topics.user("9f1c"))
        val names = PushKind.entries.map { Topics.competition("3f2a9c1e-77aa-4c1b-9d55-0c2b8f1e6a10", it) } + Topics.user("3f2a9c1e-77aa-4c1b-9d55-0c2b8f1e6a10")
        names.forEach { assertTrue(it, Regex("[a-zA-Z0-9-_.~%]+").matches(it)) }
    }
}

/** TopicSyncTest: the phone subscribes to what it should hear and drops the rest, remembering where it got to. */
@RunWith(AndroidJUnit4::class)
class TopicSyncTest {

    private class FakeTopics : TopicClient {
        val subscribed = mutableListOf<String>()
        val unsubscribed = mutableListOf<String>()
        override suspend fun subscribe(topic: String) { subscribed += topic }
        override suspend fun unsubscribe(topic: String) { unsubscribed += topic }
    }

    @Test
    fun subscribesWhatIsMissingAndDropsWhatIsExtra() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = context.getSharedPreferences("topics-test", Context.MODE_PRIVATE)
        val client = FakeTopics()
        TopicSync(client, store).apply(setOf("a", "b"))
        client.subscribed.clear()

        TopicSync(client, store).apply(setOf("b", "c"))
        assertEquals(listOf("c"), client.subscribed)
        assertEquals(listOf("a"), client.unsubscribed)
        assertEquals(setOf("b", "c"), TopicSync(client, store).current())
    }
}

/** PushServiceTest: a push that arrives while the app is open is shown on its own channel. */
@RunWith(AndroidJUnit4::class)
class PushServiceTest {

    @Test
    fun aScoresPushIsShownOnTheScoresChannel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Channels.create(context)
        val service = Robolectric.buildService(PushService::class.java).create().get()
        val message = RemoteMessage.Builder("leaguex@fcm.googleapis.com")
            .addData("channel", "scores")
            .addData("title", "MAR 1–0 RAW")
            .addData("body", "Goal")
            .addData("kind", "goal")
            .addData("match_id", "m1")
            .build()
        service.onMessageReceived(message)
        val shown = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications
        assertEquals(1, shown.size)
        assertEquals("scores", shown.single().channelId)
        assertEquals("MAR 1–0 RAW", shown.single().extras.getString("android.title"))
    }

    /** M17: the organizer records the goals, so their own phone doesn't announce them back; a follower's still does. */
    @Test
    fun theOrganizerIsNotToldWhatTheyJustRecorded() {
        val app = ApplicationProvider.getApplicationContext<LeagueXApp>()
        Channels.create(app)
        app.graph.fakes.auth.signedInAs = "org"
        kotlinx.coroutines.runBlocking {
            app.graph.db.competitions().upsert(com.leaguex.app.data.rows.CompetitionRec("c1", name = "Islamabad Futsal League", organizerId = "org"))
        }
        val service = Robolectric.buildService(PushService::class.java).create().get()
        val goal = {
            RemoteMessage.Builder("leaguex@fcm.googleapis.com")
                .addData("channel", "scores").addData("title", "MAR 1–0 RAW").addData("body", "Goal")
                .addData("kind", "goal").addData("match_id", "m1").addData("competition_id", "c1").build()
        }
        val manager = shadowOf(app.getSystemService(NotificationManager::class.java))
        service.onMessageReceived(goal())
        assertEquals("the organizer recorded it", 0, manager.allNotifications.size)

        app.graph.fakes.auth.signedInAs = "fan"
        service.onMessageReceived(goal())
        assertEquals("a follower is told", 1, manager.allNotifications.size)
    }
}
