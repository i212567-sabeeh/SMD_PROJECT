package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeAuthRemote
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.FakeLeagueRemote
import com.leaguex.app.FakeProfileRemote
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.repo.MatchRepository
import com.leaguex.app.data.repo.NewMatch
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.domain.ClockState
import com.leaguex.app.domain.Period
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.data.sync.SyncProcessor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** MatchRepositoryTest: removing an event recorded by mistake removes it everywhere, and refreshes don't bring it back. */
@RunWith(AndroidJUnit4::class)
class MatchRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = LocalDb.inMemory(context)
    private val connectivity = FakeConnectivity()
    private val league = FakeLeagueRemote()
    private val matches = MatchRepository(league, db, connectivity)
    private val sync = SyncProcessor(db, league, FakeProfileRemote(), FakeAuthRemote().apply { signedInAs = "me" })

    private val match = MatchRec("m1", "c1", 1, homeTeamId = "t1", awayTeamId = "t2", status = MatchRec.STATUS_LIVE)
    private val goal = EventRec("e1", "m1", EventRec.GOAL, "t1", "p1", minute = 3, recordedAt = "2026-11-30T14:00:00Z")

    private suspend fun localEvents() = db.events().of("m1").map { it.id }

    @Test
    fun removingAnEventWhoseUploadWasTriedStillDeletesItOnTheServer() = runTest {
        db.matches().upsert(match)
        league.matches["m1"] = match
        matches.recordEvent(goal, "Goal", "MAR vs RAW")
        // The upload reached the server, but the answer was lost: the change is still waiting, already tried once.
        league.events["e1"] = goal
        val waiting = db.outbox().observe().first().single()
        db.outbox().upsert(waiting.copy(attempts = 1))

        matches.removeEvent(goal, "Event removed", "MAR vs RAW")
        assertTrue("a delete waits to upload", db.outbox().observe().first().any { it.kind == OutboxItem.EVENT_DELETE })
        sync.runOnce()
        assertTrue("the server no longer has it", "e1" !in league.events)
    }

    /** M4: a clock change made from a screen's older copy of the match keeps the score its events gave it. */
    @Test
    fun aClockChangeKeepsTheLatestScore() = runTest {
        db.matches().upsert(match)
        league.matches["m1"] = match
        val onScreen = db.matches().get("m1")!!
        matches.recordEvent(goal, "Goal", "MAR vs RAW")
        assertEquals("the goal is counted on the phone", 1, db.matches().get("m1")!!.homeScore)

        matches.updateClock(onScreen, ClockState(Period.FIRST_HALF, 300, null), MatchRec.STATUS_LIVE, "Clock paused", "MAR vs RAW")
        val now = db.matches().get("m1")!!
        assertEquals("the goal still counts", 1, now.homeScore)
        assertEquals(300, now.clockSeconds)
        assertEquals(Period.FIRST_HALF.key, now.period)
    }

    /** A knockout match level at full time is decided by its shootout, saved with full time and uploaded with it. */
    @Test
    fun aShootoutIsSavedWithFullTime() = runTest {
        val knockout = match.copy(round = com.leaguex.app.domain.Bracket.code(2, 0), homeScore = 1, awayScore = 1)
        db.matches().upsert(knockout)
        matches.updateClock(knockout, ClockState(Period.FULL_TIME, 2400, null), MatchRec.STATUS_FINISHED, "Full time", "MAR vs RAW", shootout = 4 to 3)
        val saved = db.matches().get("m1")!!
        assertEquals(4 to 3, saved.homePens to saved.awayPens)
        val payload = db.outbox().observe().first().single { it.kind == OutboxItem.MATCH_STATE }.payload
        assertTrue(payload, payload.contains("\"home_pens\":4") && payload.contains("\"away_pens\":3"))
        assertEquals("the shootout's winner goes through", "t1", com.leaguex.app.domain.Bracket.winner(saved))
    }

    /** M3: line-ups set with no signal aren't replaced by the server's older ones before they upload. */
    @Test
    fun aRefreshKeepsLineupsWaitingToUpload() = runTest {
        league.matches["m1"] = match
        league.lineups += LineupRec("m1", "old", "t1")
        matches.saveLineups("m1", listOf(LineupRec("m1", "p1", "t1"), LineupRec("m1", "p2", "t2")), "Line-ups", "MAR vs RAW")
        matches.refreshMatch("m1")
        assertEquals(setOf("p1", "p2"), db.lineups().of("m1").map { it.playerId }.toSet())
    }

    @Test
    fun aRefreshDoesNotBringBackAnEventWaitingToBeDeleted() = runTest {
        league.matches["m1"] = match
        league.events["e1"] = goal
        matches.refreshMatch("m1")
        assertEquals(listOf("e1"), localEvents())

        connectivity.state.value = false
        matches.removeEvent(goal, "Event removed", "MAR vs RAW")
        connectivity.state.value = true
        // Back online, a refresh runs before the delete has uploaded.
        matches.refreshMatch("m1")
        assertTrue("the removed goal stays removed: ${localEvents()}", localEvents().isEmpty())
        matches.refreshCompetition("c1")
        assertTrue("and after a competition refresh: ${localEvents()}", localEvents().isEmpty())
    }

    @Test
    fun aRefreshClearsEventsTheServerNoLongerHas() = runTest {
        league.matches["m1"] = match
        db.matches().upsert(match)
        db.events().upsert(goal)
        // Another phone removed the match's only event.
        matches.refreshCompetition("c1")
        assertTrue("the ghost goal is gone: ${localEvents()}", localEvents().isEmpty())
    }

    @Test
    fun aRefreshKeepsTheLocalLineupUntilItUploads() = runTest {
        val previous = LineupRec("m1", "p1", "t1")
        val updated = LineupRec("m1", "p2", "t1")
        league.matches["m1"] = match
        league.lineups += previous
        matches.refreshMatch("m1")
        assertEquals(listOf(previous), db.lineups().of("m1"))

        connectivity.state.value = false
        matches.saveLineups("m1", listOf(updated), "Lineup", "Match day")
        connectivity.state.value = true
        matches.refreshMatch("m1")
        assertEquals(listOf(previous), league.lineups)
        assertEquals(listOf(updated), db.lineups().of("m1"))

        sync.runOnce()
        matches.refreshMatch("m1")
        assertEquals(listOf(updated), league.lineups)
        assertEquals(listOf(updated), db.lineups().of("m1"))
        assertTrue(db.outbox().pending().isEmpty())
    }

    @Test
    fun retryingFixturePublicationKeepsThePublishedSchedule() = runTest {
        league.competitions["c1"] = CompetitionRec("c1", name = "United", organizerId = "me")
        val original = NewMatch(1, "t1", "t2", null, "Court 1")

        assertTrue(matches.saveFixtures("c1", listOf(original)) is Outcome.Ok)
        val first = league.matches.values.single()
        assertTrue(matches.saveFixtures("c1", listOf(original.copy(venue = "Court 2"))) is Outcome.Ok)
        assertEquals(listOf(first), league.matches.values.toList())
        assertEquals(listOf(first), matches.observeCompetition("c1").first())
        assertEquals("running", db.competitions().observe("c1").first()?.status)
    }
}
