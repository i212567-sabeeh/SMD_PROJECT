package com.leaguex.app

import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.CompetitionDraft
import com.leaguex.app.organizer.FixturesActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** KnockoutTest: an organizer draws a tournament, a level match goes to penalties, and the winners meet in the final. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class KnockoutTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun signIn() {
        app.graph.fakes.auth.signedInAs = "org"
        app.graph.fakes.league.me = "org"
    }

    @Test
    fun aTournamentIsDrawnThenPlayedToItsFinal() {
        val league = app.graph.fakes.league
        val cup = runBlocking { league.createCompetition(CompetitionDraft(kind = CompetitionRec.KIND_TOURNAMENT, name = "Capital Futsal Cup").columns()) }
        runBlocking { app.graph.db.competitions().upsert(cup) }
        listOf("MAR" to "Margalla Strikers", "RAW" to "Rawal Lions", "KHY" to "Khyber Eagles").forEach { (code, name) ->
            league.teams[code] = TeamRec(code, name, code, captainId = "cap-$code")
            league.entries += EntryRec(cup.id, code, EntryRec.STATUS_APPROVED, requestedByCaptain = true)
        }

        val draw = FlowHarness.open(app.screen(FixturesActivity::class).putExtra(Extras.ID, cup.id))
        val makeDraw = draw.findViewById<Button>(R.id.publish)
        assertTrue("three teams can be drawn", TestViews.waitFor { makeDraw.isEnabled && makeDraw.text.toString() == app.getString(R.string.fixtures_draw) })
        makeDraw.performClick()
        assertTrue("round one is saved", TestViews.waitFor { league.matches.values.count { it.competitionId == cup.id } == 2 })
        val round1 = league.matches.values.filter { it.competitionId == cup.id }
        val bye = round1.single { it.awayTeamId == null }
        assertEquals("a bye is already decided", MatchRec.STATUS_FINISHED, bye.status)
        val played = round1.single { it.awayTeamId != null }
        assertTrue(round1.all { Bracket.stage(it.round) == 1 })

        // Level after full time; the home team wins the shootout.
        league.matches[played.id] = played.copy(status = MatchRec.STATUS_FINISHED, homeScore = 2, awayScore = 2, homePens = 5, awayPens = 4)
        val next = FlowHarness.open(app.screen(FixturesActivity::class).putExtra(Extras.ID, cup.id))
        val makeNext = next.findViewById<Button>(R.id.publish)
        assertTrue("the final can be made", TestViews.waitFor { makeNext.isEnabled && makeNext.text.toString() == app.getString(R.string.fixtures_next_round) })
        makeNext.performClick()
        assertTrue("the final is saved", TestViews.waitFor { league.matches.values.any { it.competitionId == cup.id && Bracket.stage(it.round) == 2 } })
        val final = league.matches.values.single { it.competitionId == cup.id && Bracket.stage(it.round) == 2 }
        assertEquals(setOf(bye.homeTeamId, played.homeTeamId), setOf(final.homeTeamId, final.awayTeamId))

        // The final is played; Standings says who won it instead of showing a table.
        league.matches[final.id] = final.copy(status = MatchRec.STATUS_FINISHED, homeScore = 1, awayScore = 0)
        // The database makes an organizer follow their own competition; the fake doesn't, so the test does.
        league.follows += com.leaguex.app.data.rows.FollowRec("org", cup.id)
        runBlocking { app.graph.db.competitions().upsertFollows(com.leaguex.app.data.rows.FollowRec("org", cup.id)) }
        app.graph.picked.pick(cup.id)
        val standings = FlowHarness.open(com.leaguex.app.league.StandingsActivity::class)
        val champion = league.teams.getValue(final.homeTeamId!!).name
        val named = TestViews.waitFor { TestViews.textOf(standings.window.decorView).contains(app.getString(R.string.standings_champion, champion)) }
        assertTrue("the champion is named: " + TestViews.textOf(standings.window.decorView), named)
    }

    /** After a league's last matchday, its top four start the playoffs: 1st v 4th and 2nd v 3rd. */
    @Test
    fun aLeaguesTopFourStartThePlayoffs() {
        val remote = app.graph.fakes.league
        val created = runBlocking { remote.createCompetition(CompetitionDraft(name = "Islamabad Futsal League").columns()) }
        val ifl = created.copy(playoffTeams = 4, status = "running")
        remote.competitions[ifl.id] = ifl
        runBlocking { app.graph.db.competitions().upsert(ifl) }
        val order = listOf("AAA", "BBB", "CCC", "DDD") // the final table, best first
        order.forEach { code ->
            remote.teams[code] = TeamRec(code, "$code FC", code, captainId = "cap-$code")
            remote.entries += EntryRec(ifl.id, code, EntryRec.STATUS_APPROVED, requestedByCaptain = true)
        }
        var n = 0
        for (i in order.indices) for (j in i + 1 until order.size) {
            val id = "lm${n++}"
            remote.matches[id] = MatchRec(id, ifl.id, n, homeTeamId = order[i], awayTeamId = order[j], status = MatchRec.STATUS_FINISHED, homeScore = 2, awayScore = 0)
        }

        val screen = FlowHarness.open(app.screen(FixturesActivity::class).putExtra(Extras.ID, ifl.id))
        val start = screen.findViewById<Button>(R.id.publish)
        assertTrue("every league match is played", TestViews.waitFor { start.isEnabled && start.text.toString() == app.getString(R.string.fixtures_playoffs) })
        start.performClick()
        assertTrue("the semi-finals are saved", TestViews.waitFor { remote.matches.values.count { it.competitionId == ifl.id && Bracket.isKnockout(it.round) } == 2 })
        val semis = remote.matches.values.filter { it.competitionId == ifl.id && Bracket.isKnockout(it.round) }.sortedBy { Bracket.slot(it.round) }
        assertEquals(listOf("AAA" to "DDD", "BBB" to "CCC"), semis.map { it.homeTeamId to it.awayTeamId })
    }
}
