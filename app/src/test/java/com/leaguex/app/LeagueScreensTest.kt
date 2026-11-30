package com.leaguex.app

import android.os.Looper
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.leaguex.app.data.rows.ProfileRec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FlowHarness.open
import com.leaguex.app.captains.RegisterTeamActivity
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.domain.CompetitionDraft
import com.leaguex.app.domain.TeamDraft
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.league.MatchesActivity
import com.leaguex.app.league.StandingsActivity
import com.leaguex.app.news.TeamsActivity
import com.leaguex.app.news.SearchActivity
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

/** EmptyTabsTest and RegisterTeamTest: screens drawn from the phone's copy and the fake backend. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class LeagueScreensTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun signIn() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.me = "me"
    }

    /** Someone who follows nothing sees each tab's empty state, with a way forward, and nothing crashes (Review Focus 3). */
    @Test
    fun emptyTabs() {
        val home = open(HomeActivity::class)
        assertTrue("Home welcomes", TestViews.waitFor { home.findViewById<android.view.View>(R.id.welcome).isVisible })
        val matches = open(MatchesActivity::class)
        assertTrue("Matches is empty", TestViews.waitFor { matches.findViewById<android.view.View>(R.id.emptyArea).isVisible })
        val standings = open(StandingsActivity::class)
        assertTrue("Standings says so", TestViews.waitFor { TestViews.textOf(standings.window.decorView).contains(app.getString(R.string.standings_empty_title)) })
        val teams = open(TeamsActivity::class)
        assertTrue("Teams says so", TestViews.waitFor { TestViews.textOf(teams.window.decorView).contains(app.getString(R.string.teams_empty_title)) })
    }

    /** A captain enters their team with a join code, and the request waits for the organizer. */
    @Test
    fun registeringATeamWaitsForApproval() {
        val league = app.graph.fakes.league
        val competition = runBlocking {
            league.me = "organizer"
            league.createCompetition(CompetitionDraft(name = "Islamabad Futsal League").columns()).also { league.me = "me" }
        }
        runBlocking { app.graph.teams.createTeam(TeamDraft("Margalla Strikers", "MAR", "#1F3FD1")) }
        val screen = open(RegisterTeamActivity::class)
        assertTrue("the captain's team is offered", TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains("Margalla Strikers") })
        screen.findViewById<EditText>(R.id.joinCode).setText(league.joinCodes.getValue(competition.id))
        screen.findViewById<Button>(R.id.send).performClick()
        TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains(app.getString(R.string.register_sent_title_plain)) }
        val shown = TestViews.textOf(screen.window.decorView)
        assertTrue(shown, shown.contains(app.getString(R.string.register_sent_title_plain)))
        assertTrue(shown, shown.contains("Islamabad Futsal League"))
    }

    /** Search finds a team by part of its name as you type (offline, from the phone), and says so when nothing matches. */
    @Test
    fun searchFindsAndSaysWhenNothingMatches() {
        (app.graph.connectivity as FakeConnectivity).state.value = false
        MatchDay.seed(app)
        val screen = open(com.leaguex.app.news.SearchActivity::class)
        val box = screen.findViewById<EditText>(R.id.query)
        box.setText("margalla")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        assertTrue("the team is found", TestViews.waitFor { TestViews.textOf(screen.window.decorView).contains("Margalla Strikers") })
        box.setText("zzzz")
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        assertTrue("nothing matches", TestViews.waitFor { screen.findViewById<android.view.View>(R.id.emptyArea).isVisible })
    }

    @Test
    fun duplicateSearchResultsOpenTheExactLeagueAndPlayerTapped() {
        (app.graph.connectivity as FakeConnectivity).state.value = false
        runBlocking {
            app.graph.db.competitions().upsert(
                CompetitionRec("c1", name = "United", organizerId = "me"),
                CompetitionRec("c2", name = "United", organizerId = "me"),
            )
            app.graph.db.people().upsert(ProfileRec("p1", fullName = "United"), ProfileRec("p2", fullName = "United"))
        }
        val screen = open(SearchActivity::class)
        screen.findViewById<EditText>(R.id.query).setText("united")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val list = screen.findViewById<RecyclerView>(R.id.list)
        assertTrue(TestViews.waitFor { list.childCount == 4 })
        fun tap(index: Int): String? {
            list.getChildAt(index).performClick()
            return shadowOf(app).nextStartedActivity?.getStringExtra(Extras.ID)
        }
        assertEquals(setOf("c1", "c2"), setOf(tap(0), tap(1)))
        assertEquals(setOf("p1", "p2"), setOf(tap(2), tap(3)))
    }
}
