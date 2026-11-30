package com.leaguex.app.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.LeagueXApp
import com.leaguex.app.domain.CompetitionDraft
import com.leaguex.app.fakes
import com.leaguex.app.domain.TeamDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** CodesTest: join and invite codes reach the backend as it writes them, however they were typed. */
@RunWith(AndroidJUnit4::class)
class CodesTest {

    private val app: LeagueXApp get() = ApplicationProvider.getApplicationContext()

    @Test
    fun joinCodesGetTheirHyphenAndCapitals() {
        assertEquals("IFL-7K2QX9", Codes.join("IFL-7K2QX9"))
        assertEquals("IFL-7K2QX9", Codes.join("ifl7k2qx9"))
        assertEquals("IFL-7K2QX9", Codes.join(" ifl 7k2 qx9 "))
        assertEquals("A-7K2QX9", Codes.join("a7k2qx9"))
    }

    @Test
    fun inviteCodesDropSpacesAndHyphens() {
        assertEquals("7K2QXP4M9C", Codes.invite("7k2qx-p4m9c"))
        assertEquals("7K2QXP4M9C", Codes.invite(" 7K2Q XP4M 9C "))
    }

    /** A captain types the join code without its hyphen, and a player types the invite code in two halves. */
    @Test
    fun codesTypedLooselyStillWork() = runBlocking {
        val league = app.graph.fakes.league
        app.graph.fakes.auth.signedInAs = "me"
        league.me = "organizer"
        val competition = league.createCompetition(CompetitionDraft(name = "Islamabad Futsal League").columns())
        league.me = "me"
        val team = (app.graph.teams.createTeam(TeamDraft("Margalla Strikers", "MAR", "#1F3FD1")) as Outcome.Ok).value

        val joinCode = league.joinCodes.getValue(competition.id).replace("-", "").lowercase()
        assertTrue("join code without its hyphen", app.graph.teams.requestEntry(joinCode, team.id) is Outcome.Ok)
        val invite = league.inviteCodes.getValue(team.id).chunked(5).joinToString("-").lowercase()
        assertTrue("invite code in two halves", app.graph.teams.previewInvite(invite) is Outcome.Ok)
    }
}
