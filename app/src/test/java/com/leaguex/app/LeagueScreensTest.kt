package com.leaguex.app

import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.leaguex.app.data.rows.ProfileRec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FlowHarness.open
import com.leaguex.app.captains.RegisterTeamActivity
import com.leaguex.app.domain.CompetitionDraft
import com.leaguex.app.domain.TeamDraft
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.league.MatchesActivity
import com.leaguex.app.league.StandingsActivity
import com.leaguex.app.news.TeamsActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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

    /** 11 Filters: a city and a position narrow the search with no name typed; the chips say what's on; Clear filters resets. */
    @Test
    fun filtersNarrowSearchToAPlaceAndAPosition() {
        (app.graph.connectivity as FakeConnectivity).state.value = false
        runBlocking {
            app.graph.db.people().upsert(
                ProfileRec("p1", fullName = "Zain Abbas", positions = listOf("Forward"), province = "Punjab", city = "Lahore"),
                ProfileRec("p2", fullName = "Hamza Ali", positions = listOf("Defender"), province = "Punjab", city = "Lahore"),
                ProfileRec("p3", fullName = "Usman Tariq", positions = listOf("Forward"), province = "Sindh", city = "Karachi"),
            )
        }
        val screen = open(com.leaguex.app.news.SearchActivity::class)
        val city = screen.findViewById<Chip>(R.id.city)
        val position = screen.findViewById<Chip>(R.id.position)
        assertTrue("the filter chips show", city.isShown && position.isShown)
        assertEquals(app.getString(R.string.search_filter_place), city.text.toString())
        assertFalse("no filter is on yet", city.isChecked || position.isChecked)

        screen.findViewById<android.view.View>(R.id.moreFilters).performClick()
        val sheet = requireNotNull(FlowHarness.sheet()) { "the Filters sheet opens" }
        sheet.findViewById<AutoCompleteTextView>(R.id.city).setText("Lahore", false)
        sheet.findViewById<ChipGroup>(R.id.positions).children.filterIsInstance<Chip>().first { it.text == "Forward" }.isChecked = true
        sheet.findViewById<android.view.View>(R.id.show).performClick()

        val text = { TestViews.textOf(screen.window.decorView) }
        assertTrue("only Lahore's forward", TestViews.waitFor { text().contains("Zain Abbas") && !text().contains("Hamza Ali") && !text().contains("Usman Tariq") })
        assertEquals("Lahore", city.text.toString())
        assertEquals("Forward", position.text.toString())
        assertTrue(city.isChecked && position.isChecked)

        screen.findViewById<android.view.View>(R.id.position).performClick()
        val again = requireNotNull(FlowHarness.sheet()) { "a chip opens the sheet too" }
        again.findViewById<ChipGroup>(R.id.positions).children.filterIsInstance<Chip>().forEach { it.isChecked = it.text == "Goalkeeper" }
        again.findViewById<android.view.View>(R.id.show).performClick()
        assertTrue("no goalkeeper in Lahore", TestViews.waitFor { screen.findViewById<android.view.View>(R.id.emptyArea).isVisible })
        assertTrue(text().contains(app.getString(R.string.search_clear_filters)))
        screen.findViewById<android.view.View>(R.id.empty).findViewById<Button>(R.id.button).performClick()
        assertTrue("Clear filters turns them off", TestViews.waitFor { !city.isChecked && !position.isChecked && !screen.findViewById<android.view.View>(R.id.emptyArea).isVisible })
        assertEquals(app.getString(R.string.search_filter_place), city.text.toString())
    }
}
