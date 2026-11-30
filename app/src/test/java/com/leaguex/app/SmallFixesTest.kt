package com.leaguex.app

import android.view.View
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.FollowRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.home.HomeActivity
import com.leaguex.app.matchday.LineupsActivity
import com.leaguex.app.matchday.RecordMatchActivity
import com.leaguex.app.players.EditProfileActivity
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The four small fixes after the review: edit name and positions, true code examples, one Start, honest Remind me. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h917dp-xxhdpi")
class SmallFixesTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun signIn() {
        app.graph.fakes.auth.signedInAs = "me"
        app.graph.fakes.league.me = "me"
    }

    @Test
    fun editProfileChangesNameAndPositions() {
        val me = ProfileRec("me", fullName = "Zain Abas", positions = listOf("Forward"))
        app.graph.fakes.profiles.profiles["me"] = me
        runBlocking { app.graph.db.profiles().upsert(me) }
        val screen = FlowHarness.open(app.screen(EditProfileActivity::class))
        val name = screen.findViewById<EditText>(R.id.name)
        assertTrue("the name loads", TestViews.waitFor { name.text.toString() == "Zain Abas" })
        val chips = screen.findViewById<ChipGroup>(R.id.positions)
        val ticked = { (0 until chips.childCount).map { chips.getChildAt(it) as Chip }.filter { it.isChecked }.map { it.text.toString() } }
        assertEquals("the saved positions are ticked, and only those", listOf("Forward"), ticked())

        name.setText("Zain Abbas")
        (0 until chips.childCount).map { chips.getChildAt(it) as Chip }.first { it.text == "Defender" }.isChecked = true
        screen.findViewById<View>(R.id.save).performClick()
        assertTrue("saved", TestViews.waitFor { app.graph.fakes.profiles.profiles["me"]?.fullName == "Zain Abbas" })
        assertEquals(setOf("Defender", "Forward"), app.graph.fakes.profiles.profiles["me"]?.positions?.toSet())
    }

    @Test
    fun codeHelpShowsRealFormats() {
        val invite = app.getString(R.string.join_code_help)
        assertTrue(invite, Regex("\\b[A-HJ-NP-Z2-9]{10}\\b").containsMatchIn(invite))
        assertTrue(app.getString(R.string.register_join_code_help), Regex("\\b[A-Z]{1,3}-[A-HJ-NP-Z2-9]{6}\\b").containsMatchIn(app.getString(R.string.register_join_code_help)))
        assertTrue(app.getString(R.string.edit_team_code_help), app.getString(R.string.edit_team_code_help).contains("2 to 4"))
    }

    @Test
    fun aDoubleTapOnStartOpensOneRecording() {
        MatchDay.seed(app)
        val lineups = FlowHarness.open(app.screen(LineupsActivity::class).putExtra(Extras.ID, MatchDay.MATCH))
        assertTrue("the squads load", TestViews.waitFor { TestViews.textOf(lineups.window.decorView).contains("Zain Abbas") })
        val start = lineups.findViewById<View>(R.id.start)
        start.performClick()
        start.performClick()
        assertTrue(TestViews.waitFor { lineups.isFinishing })
        TestViews.waitFor(500) { false }
        assertEquals(RecordMatchActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
        assertNull("only one Record match", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun remindMeTurnsRemindersOnWhenTheyWereOff() {
        val league = app.graph.fakes.league
        league.prefs = PrefsRec("me", reminders = false)
        league.competitions["c1"] = CompetitionRec("c1", name = "Islamabad Futsal League", organizerId = "org")
        league.follows += FollowRec("me", "c1")
        val next = MatchRec("m5", "c1", 5, homeTeamId = MatchDay.HOME, awayTeamId = MatchDay.AWAY, kickoffAt = Instant.now().plusSeconds(86_400).toString())
        league.matches["m5"] = next
        MatchDay.seed(app, next)
        runBlocking {
            app.graph.db.prefs().upsert(PrefsRec("me", reminders = false))
            app.graph.db.competitions().upsertFollows(FollowRec("me", "c1"))
        }
        val home = FlowHarness.open(app.screen(HomeActivity::class))
        val remind = home.findViewById<View>(R.id.secondary)
        assertTrue("Remind me shows", TestViews.waitFor { remind.isShown && (remind as android.widget.TextView).text == app.getString(R.string.home_remind_me) })
        remind.performClick()
        assertTrue("reminders are on now", TestViews.waitFor { league.prefs?.reminders == true })
        assertEquals(true, runBlocking { app.graph.db.prefs().observe("me").first() }?.reminders)
    }
}
