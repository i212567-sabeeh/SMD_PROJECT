package com.leaguex.app.domain

import com.leaguex.app.data.rows.MatchRec
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** BracketTest: the draw, byes, the next round, penalties deciding a level match, playoff seeds and round names. */
class BracketTest {

    private fun ko(slot: Int, round: Int, home: String?, away: String?, h: Int = 0, a: Int = 0, pens: Pair<Int, Int>? = null, done: Boolean = true) =
        MatchRec(
            "m$round$slot", "c1", Bracket.code(round, slot), homeTeamId = home, awayTeamId = away, homeScore = h, awayScore = a,
            homePens = pens?.first, awayPens = pens?.second, status = if (done) MatchRec.STATUS_FINISHED else MatchRec.STATUS_SCHEDULED,
        )

    @Test
    fun sixTeamsMakeABracketOfEightWithTwoByesThatNeverMeet() {
        val teams = listOf("a", "b", "c", "d", "e", "f")
        val draw = Bracket.draw(teams, Random(7))
        assertEquals(4, draw.size)
        assertEquals(2, draw.count { it.second == null })
        assertEquals("every team once", teams.toSet(), draw.flatMap { listOfNotNull(it.first, it.second) }.toSet())
        assertEquals(6, draw.sumOf { listOfNotNull(it.first, it.second).size })
        assertTrue("byes are spread, so two byes never meet in round two", draw[0].second == null && draw[2].second == null)
    }

    @Test
    fun aDrawIsRandomButTheSameForTheSameSeed() {
        val teams = (1..8).map { "t$it" }
        assertEquals(Bracket.draw(teams, Random(1)), Bracket.draw(teams, Random(1)))
        assertTrue((2..20).any { Bracket.draw(teams, Random(it)) != Bracket.draw(teams, Random(1)) })
    }

    @Test
    fun theNextRoundPairsWinnersInBracketOrder() {
        val round1 = listOf(
            ko(0, 1, "a", null),                        // a bye
            ko(1, 1, "b", "c", h = 1, a = 2),           // c wins
            ko(2, 1, "d", "e", h = 1, a = 1, pens = 4 to 3), // level: d on penalties
            ko(3, 1, "f", "g", h = 3, a = 0),           // f wins
        )
        assertEquals(listOf("a" to "c", "d" to "f"), Bracket.nextRound(round1))
    }

    @Test
    fun noNextRoundWhileAMatchIsUndecidedOrAfterTheFinal() {
        val open = listOf(ko(0, 1, "a", "b", h = 1, a = 0), ko(1, 1, "c", "d", done = false))
        assertNull(Bracket.nextRound(open))
        val level = listOf(ko(0, 1, "a", "b", h = 1, a = 0), ko(1, 1, "c", "d", h = 2, a = 2))
        assertNull("a level knockout match needs its shootout", Bracket.nextRound(level))
        val final = listOf(ko(0, 1, "a", "b", h = 1, a = 0), ko(1, 1, "c", "d", h = 0, a = 1), ko(0, 2, "a", "d", h = 2, a = 1))
        assertNull(Bracket.nextRound(final))
        assertEquals("a", Bracket.champion(final))
    }

    @Test
    fun leagueMatchdaysAreNotKnockoutRounds() {
        val league = MatchRec("m1", "c1", 3, homeTeamId = "a", awayTeamId = "b")
        assertTrue(!Bracket.isKnockout(league.round))
        assertNull("a league has no next knockout round", Bracket.nextRound(listOf(league)))
        assertEquals(2, Bracket.stage(Bracket.code(2, 5)))
        assertEquals(5, Bracket.slot(Bracket.code(2, 5)))
    }

    @Test
    fun playoffSeedsKeepTheTopTwoApartUntilTheFinal() {
        val table = (1..8).map { "t$it" }
        assertEquals(listOf("t1" to "t2"), Bracket.playoffSeeds(table, 2))
        assertEquals(listOf("t1" to "t4", "t2" to "t3"), Bracket.playoffSeeds(table, 4))
        assertEquals(listOf("t1" to "t8", "t4" to "t5", "t2" to "t7", "t3" to "t6"), Bracket.playoffSeeds(table, 8))
    }

    @Test
    fun roundsAreNamedByHowManyMatchesTheyHave() {
        assertEquals("Final", Bracket.stageName(1))
        assertEquals("Semi-finals", Bracket.stageName(2))
        assertEquals("Quarter-finals", Bracket.stageName(4))
        assertEquals("Round of 16", Bracket.stageName(8))
    }
}
