package com.leaguex.app

import android.app.Activity
import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FlowHarness.sheet
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.kit.MatchClock
import com.leaguex.app.matchday.RecordMatchActivity
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** A match between Margalla Strikers and Rawal Lions, saved on the phone as an organizer would have it. */
internal object MatchDay {
    const val MATCH = "m1"
    const val HOME = "t-mar"
    const val AWAY = "t-raw"

    fun seed(app: LeagueXApp, match: MatchRec = MatchRec(MATCH, "c1", 1, homeTeamId = HOME, awayTeamId = AWAY), events: List<EventRec> = emptyList()) = runBlocking {
        val db = app.graph.db
        db.competitions().upsert(CompetitionRec("c1", name = "Islamabad Futsal League", organizerId = "me"))
        db.teams().upsert(TeamRec(HOME, "Margalla Strikers", "MAR", captainId = "p1"), TeamRec(AWAY, "Rawal Lions", "RAW", captainId = "p2"))
        db.members().upsert(MemberRec(HOME, "p1"), MemberRec(AWAY, "p2"))
        db.people().upsert(ProfileRec("p1", fullName = "Zain Abbas"), ProfileRec("p2", fullName = "Ali Raza"))
        db.matches().upsert(match)
        if (events.isNotEmpty()) db.events().upsert(*events.toTypedArray())
    }

    fun open(app: LeagueXApp): Activity = FlowHarness.open(app.screen(RecordMatchActivity::class).putExtra(Extras.ID, MATCH))

    fun shown(activity: Activity) = TestViews.textOf(activity.window.decorView)
}

/** RecordMatchTest: a goal recorded with no signal shows at once, waits to upload, and counts in the score. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class RecordMatchTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun signIn() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.me = "me"
    }

    @Test
    fun anOfflineGoalForTheSelectedPlayerWaitsToUpload() {
        (app.graph.connectivity as FakeConnectivity).state.value = false
        MatchDay.seed(app)
        runBlocking {
            app.graph.db.members().upsert(MemberRec(MatchDay.HOME, "p1", 9), MemberRec(MatchDay.HOME, "p3", 11))
            app.graph.db.people().upsert(ProfileRec("p3", fullName = "Zain Abbas"))
        }
        val screen = MatchDay.open(app)
        val kickOff = screen.findViewById<TextView>(R.id.startSecond)
        assertTrue("Kick off shows", TestViews.waitFor { kickOff.isVisible && kickOff.text == app.getString(R.string.record_kick_off) })
        kickOff.performClick()

        val goal = screen.findViewById<View>(R.id.homeEvents).findViewById<View>(R.id.goal)
        assertTrue("the event buttons show once the match is on", TestViews.waitFor { goal.isVisible && goal.isShown })
        goal.performClick()
        TestViews.idle()
        val sheet = sheet()!!.window!!.decorView
        val scorer = sheet.findViewById<View>(R.id.scorer).findViewById<AutoCompleteTextView>(R.id.dropdown)
        val selection = (0 until scorer.adapter.count).first { scorer.adapter.getItem(it) == "#11 Zain Abbas" }
        scorer.setText("#11 Zain Abbas", false)
        scorer.onItemClickListener.onItemClick(null, null, selection, selection.toLong())
        sheet.findViewById<View>(R.id.save).performClick()

        assertTrue("the goal waits to upload: ${MatchDay.shown(screen)}", TestViews.waitFor { MatchDay.shown(screen).contains(app.getString(R.string.row_waiting_to_upload)) })
        assertTrue("the goal is in the timeline", MatchDay.shown(screen).contains("Zain Abbas"))
        assertTrue("the score reads 1–0", TestViews.waitFor { screen.findViewById<TextView>(R.id.score).text == "1–0" })
        val outbox = runBlocking { app.graph.db.outbox().observe().first() }
        assertEquals("one goal waits in the outbox", 1, outbox.count { it.kind == OutboxItem.EVENT_INSERT })
        assertEquals("nothing reached the server", 0, app.graph.fakes.league.eventUploads.size)
        assertEquals("the selected player scored", "p3", runBlocking {
            app.graph.db.events().of(MatchDay.MATCH).single { it.kind == EventRec.GOAL }.playerId
        })
        val saved = runBlocking { app.graph.db.matches().get(MatchDay.MATCH)!! }
        assertEquals(1, saved.homeScore)
        assertEquals(MatchRec.STATUS_LIVE, saved.status)
    }
}

/** RecordMatchRestoreTest: closing and reopening Record match keeps the running clock and the events. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class RecordMatchRestoreTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun theClockAndEventsSurviveARestart() {
        val started = Instant.now().minusSeconds(125)
        MatchDay.seed(
            app,
            MatchRec(
                MatchDay.MATCH, "c1", 1, homeTeamId = MatchDay.HOME, awayTeamId = MatchDay.AWAY, status = MatchRec.STATUS_LIVE,
                period = "first_half", clockSeconds = 0, clockRunningSince = started.toString(), homeScore = 1,
            ),
            listOf(EventRec("e1", MatchDay.MATCH, EventRec.GOAL, MatchDay.HOME, "p1", minute = 2, recordedAt = started.toString())),
        )
        val first = MatchDay.open(app)
        val clockOf = { a: Activity -> a.findViewById<TextView>(R.id.clock).text.toString() }
        // The clock shows the time since kick-off, give or take the second it ticks on.
        val close = {
            val elapsed = ((System.currentTimeMillis() - started.toEpochMilli()) / 1000).toInt()
            (elapsed - 1..elapsed + 1).map { MatchClock.text(it, 20) }
        }
        assertTrue("the clock reads the time since kick-off", TestViews.waitFor { clockOf(first) in close() })

        // The screen is rebuilt from scratch, as after the app was closed.
        val controller = Robolectric.buildActivity(RecordMatchActivity::class.java, first.intent).setup()
        first.finish()
        val again = controller.get()
        assertTrue("the clock carries on", TestViews.waitFor { clockOf(again) in close() })
        assertTrue("the goal is still there", TestViews.waitFor { MatchDay.shown(again).contains("Zain Abbas") })
        assertEquals("1–0", again.findViewById<TextView>(R.id.score).text.toString())
    }
}

/** The organizer can move any fixture from its Match page, not only the competition's next one. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class MatchPageEditTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun editOnAMatchPageMovesThatMatch() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.me = "me"
        val later = MatchRec("m9", "c1", 7, homeTeamId = MatchDay.HOME, awayTeamId = MatchDay.AWAY, venue = "Court 1", kickoffAt = "2026-12-14T14:00:00Z")
        MatchDay.seed(app, later.copy(id = MatchDay.MATCH, round = 1))
        runBlocking { app.graph.db.matches().upsert(later) }
        app.graph.fakes.league.matches["m9"] = later
        val page = FlowHarness.open(app.screen(com.leaguex.app.league.MatchActivity::class).putExtra(Extras.ID, "m9"))
        val edit = page.findViewById<View>(R.id.edit)
        assertTrue("the organizer can edit", TestViews.waitFor { edit.isShown })
        edit.performClick()
        TestViews.idle()
        val sheet = sheet()
        assertTrue("Edit match opens over the page", sheet != null)
        sheet!!.window!!.decorView.findViewById<AutoCompleteTextView>(R.id.court).setText("Court 2", false)
        sheet.window!!.decorView.findViewById<View>(R.id.save).performClick()
        assertTrue("that match moved: ${app.graph.fakes.league.matches["m9"]?.venue}", TestViews.waitFor { app.graph.fakes.league.matches["m9"]?.venue == "Court 2" })
    }
}

