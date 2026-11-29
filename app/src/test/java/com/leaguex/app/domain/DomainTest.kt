package com.leaguex.app.domain

import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.home.HomeKind
import com.leaguex.app.home.homeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** CreateDraftTest, TeamDraftTest, HomeStateTest, FixturesTest, StandingsTest, StatsTest and ClockStateTest. */
class CreateDraftTest {
    @Test
    fun aLeagueNeedsANameAndSensiblePoints() {
        assertEquals(listOf(DraftProblem.NAME_REQUIRED), CompetitionDraft(name = "  ").problems())
        assertEquals(listOf(DraftProblem.POINTS_ORDER), CompetitionDraft(name = "IFL", pointsWin = 1, pointsDraw = 3).problems())
        assertEquals(listOf(DraftProblem.HALF_LENGTH), CompetitionDraft(name = "IFL", halfMinutes = 2).problems())
        assertEquals(emptyList<DraftProblem>(), CompetitionDraft(name = "Islamabad Futsal League").problems())
    }
}

class TeamDraftTest {
    @Test
    fun shortCodesAreTwoToFourLettersOrDigits() {
        assertEquals("MAR", TeamDraft("Margalla Strikers", " mar ", "#1F3FD1").code)
        assertEquals(emptyList<TeamProblem>(), TeamDraft("Margalla Strikers", "mar", "#1F3FD1").problems())
        assertEquals(listOf(TeamProblem.SHORT_CODE), TeamDraft("Margalla Strikers", "M", "#1F3FD1").problems())
        assertEquals(listOf(TeamProblem.SHORT_CODE), TeamDraft("Margalla Strikers", "MARGS", "#1F3FD1").problems())
        assertEquals(listOf(TeamProblem.NAME), TeamDraft("M", "MAR", "#1F3FD1").problems())
    }
}

class HomeStateTest {
    private val league = CompetitionRec(id = "c1", name = "IFL", organizerId = "org")

    @Test
    fun nothingPickedIsNothingFollowed() {
        assertEquals(HomeKind.NOTHING_FOLLOWED, homeState(null, "me", hasLiveMatch = false, online = true).kind)
    }

    @Test
    fun anOrganizersLeague() {
        val state = homeState(league, "org", hasLiveMatch = false, online = true)
        assertEquals(HomeKind.LEAGUE, state.kind)
        assertTrue(state.organizer)
        assertFalse(homeState(league, "me", hasLiveMatch = false, online = true).organizer)
    }

    @Test
    fun liveOfflineAndTournaments() {
        assertTrue(homeState(league, "me", hasLiveMatch = true, online = true).live)
        assertTrue(homeState(league, "me", hasLiveMatch = false, online = false).offline)
        assertEquals(HomeKind.TOURNAMENT, homeState(league.copy(kind = CompetitionRec.KIND_TOURNAMENT), "me", false, true).kind)
    }
}

class FixturesTest {
    private fun pairsOf(rounds: List<Round>) = rounds.flatMap { r -> r.pairs.map { setOf(it.first, it.second) } }

    @Test
    fun fourTeamsPlayEachOtherOnce() {
        val rounds = Fixtures.roundRobin(listOf("A", "B", "C", "D"), homeAndAway = false)
        assertEquals(3, rounds.size)
        assertTrue(rounds.all { it.pairs.size == 2 })
        assertEquals(6, pairsOf(rounds).toSet().size)
        assertEquals(6, pairsOf(rounds).size)
        assertTrue(rounds.all { r -> r.pairs.flatMap { listOf(it.first, it.second) }.toSet().size == 4 })
    }

    @Test
    fun anOddTeamSitsOutOncePerRoundRobin() {
        val rounds = Fixtures.roundRobin(listOf("A", "B", "C", "D", "E"), homeAndAway = false)
        assertEquals(5, rounds.size)
        assertTrue(rounds.all { it.pairs.size == 2 })
        for (team in listOf("A", "B", "C", "D", "E")) {
            assertEquals(team, 1, rounds.count { r -> r.pairs.none { team == it.first || team == it.second } })
        }
        assertEquals(10, pairsOf(rounds).toSet().size)
    }

    @Test
    fun homeAndAwayMirrorsTheFirstHalf() {
        val rounds = Fixtures.roundRobin(listOf("A", "B", "C", "D"), homeAndAway = true)
        assertEquals(6, rounds.size)
        assertEquals((1..6).toList(), rounds.map { it.number })
        for (n in 0 until 3) assertEquals(rounds[n].pairs.map { it.second to it.first }, rounds[n + 3].pairs)
    }
}

class StandingsTest {
    private fun result(home: String, away: String, hs: Int, aws: Int, finished: Boolean = true) =
        MatchRec(id = "$home$away", competitionId = "c", round = 1, homeTeamId = home, awayTeamId = away,
            status = if (finished) MatchRec.STATUS_FINISHED else MatchRec.STATUS_SCHEDULED, homeScore = hs, awayScore = aws)

    @Test
    fun pointsForWinsAndDraws() {
        val table = Standings.table(listOf(result("A", "B", 2, 1), result("C", "D", 1, 1)), listOf("A", "B", "C", "D"), PointsRules())
        assertEquals(listOf("A", "C", "D", "B"), table.map { it.teamId })
        assertEquals(3, table[0].pts)
        assertEquals(1, table[1].pts)
        assertEquals(1, table[0].gd)
    }

    @Test
    fun customPoints() {
        val table = Standings.table(listOf(result("A", "B", 2, 1)), listOf("A", "B"), PointsRules(win = 2, draw = 1, loss = 0))
        assertEquals(2, table.first { it.teamId == "A" }.pts)
    }

    @Test
    fun tiesSplitByGoalDifferenceThenGoalsThenHeadToHead() {
        // A and B both win once and lose once with the same goals; A beat B, so A is above B.
        val matches = listOf(result("A", "B", 1, 0), result("B", "C", 1, 0), result("C", "A", 1, 0))
        val table = Standings.table(matches, listOf("C", "B", "A"), PointsRules())
        // All three on 3 points, goal difference 0 and 1 goal scored; head to head among all three is also level,
        // so names decide.
        assertEquals(listOf("A", "B", "C"), table.map { it.teamId })
        val two = Standings.table(listOf(result("A", "B", 1, 0), result("B", "C", 2, 0), result("A", "C", 0, 1)), listOf("A", "B", "C"), PointsRules())
        // A: W1 L1 GF1 GA1; B: W1 L1 GF2 GA1; C: W1 L1 GF1 GA2 → B (gd +1), A (0), C (−1).
        assertEquals(listOf("B", "A", "C"), two.map { it.teamId })
        // A and B both finish on 3 points, goal difference 0 and 2 goals scored; B beat A, so B is above A.
        val h2h = Standings.table(
            listOf(result("B", "A", 1, 0), result("A", "C", 2, 1), result("D", "B", 2, 1)),
            listOf("A", "B", "C", "D"), PointsRules(),
        )
        assertEquals("B beat A head to head", listOf("D", "B", "A", "C"), h2h.map { it.teamId })
    }

    @Test
    fun onlyFinishedMatchesCount() {
        val table = Standings.table(listOf(result("A", "B", 2, 1, finished = false)), listOf("A", "B"), PointsRules())
        assertTrue(table.all { it.p == 0 && it.pts == 0 })
    }
}

class StatsTest {
    private fun event(kind: String, player: String, assist: String? = null) =
        EventRec(id = "$kind$player$assist${counter++}", matchId = "m", kind = kind, playerId = player, assistId = assist, recordedAt = "")

    private var counter = 0

    @Test
    fun goalsAssistsAndCards() {
        val events = listOf(
            event(EventRec.GOAL, "zain", "usman"), event(EventRec.GOAL, "zain"), event(EventRec.GOAL, "usman", "hamza"),
            event(EventRec.YELLOW, "faizan"), event(EventRec.RED, "faizan"), event(EventRec.YELLOW, "zain"),
        )
        assertEquals(listOf(StatLine("zain", 2), StatLine("usman", 1)), Stats.goals(events))
        assertEquals(setOf(StatLine("usman", 1), StatLine("hamza", 1)), Stats.assists(events).toSet())
        assertEquals(CardLine("faizan", yellow = 1, red = 1), Stats.cards(events).first())
    }

    @Test
    fun anOwnGoalCountsForTheTeamNotTheScorer() {
        val own = EventRec("og1", "m", EventRec.GOAL, teamId = "mar", playerId = "ali", note = EventRec.NOTE_OWN_GOAL, recordedAt = "")
        val events = listOf(own, event(EventRec.GOAL, "zain"))
        assertEquals(listOf(StatLine("zain", 1)), Stats.goals(events))
        assertEquals(0, Stats.playerRecord("ali", events, emptyList()).goals)
    }
}

class ClockStateTest {
    @Test
    fun pausingAndResuming() {
        val started = ClockState().start(now = 0, halfMinutes = 20)
        assertEquals(Period.FIRST_HALF, started.period)
        val paused = started.pause(now = 125_000)
        assertEquals(125, paused.elapsedAt(now = 999_000))
        val resumed = paused.resume(now = 200_000)
        assertEquals(185, resumed.elapsedAt(now = 260_000))
    }

    @Test
    fun halfTimeThenTheSecondHalf() {
        val halfTime = ClockState().start(0, 20).endPeriod(now = 1_260_000, halfMinutes = 20)
        assertEquals(Period.HALF_TIME, halfTime.period)
        val second = halfTime.start(now = 2_000_000, halfMinutes = 20)
        assertEquals(Period.SECOND_HALF, second.period)
        assertEquals(1200, second.elapsedAt(now = 2_000_000))
        assertEquals(Period.FULL_TIME, second.endPeriod(now = 3_300_000, halfMinutes = 20).period)
    }

    @Test
    fun periodsEndAtTheirMinute() {
        assertEquals(20, Period.FIRST_HALF.endMinute(20))
        assertEquals(40, Period.SECOND_HALF.endMinute(20))
    }
}
