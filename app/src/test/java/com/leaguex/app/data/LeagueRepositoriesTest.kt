package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeAuthRemote
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.FakeLeagueRemote
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.repo.CompetitionRepository
import com.leaguex.app.data.repo.PickedCompetition
import com.leaguex.app.data.repo.TeamRepository
import com.leaguex.app.domain.CompetitionDraft
import com.leaguex.app.domain.TeamDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** CompetitionRepositoryTest and TeamRepositoryTest, on an in-memory phone database and a fake league backend. */
@RunWith(AndroidJUnit4::class)
class LeagueRepositoriesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = LocalDb.inMemory(context)
    private val connectivity = FakeConnectivity()
    private val remote = FakeLeagueRemote()
    private val auth = AuthRepository(FakeAuthRemote().apply { signedInAs = "me" }, db, connectivity)
    private val picked = PickedCompetition(context)
    private val competitions = CompetitionRepository(remote, db, connectivity, auth, picked)
    private val teams = TeamRepository(remote, db, connectivity, auth)

    @Test
    fun creatingALeagueStoresItFollowsItAndPicksIt() = runTest {
        val created = (competitions.create(CompetitionDraft(name = "Islamabad Futsal League")) as Outcome.Ok).value
        assertEquals("Islamabad Futsal League", db.competitions().get(created.id)?.name)
        assertEquals(listOf(created.id), competitions.observeMine().first().map { it.competition.id })
        assertNotNull(competitions.observeJoinCode(created.id).first())
        assertEquals(created.id, picked.id.value)
    }

    @Test
    fun creatingOfflineStoresNothing() = runTest {
        connectivity.state.value = false
        assertEquals(Outcome.Failed(Failure.OFFLINE), competitions.create(CompetitionDraft(name = "IFL")))
        assertEquals(emptyList<Any>(), db.competitions().all())
    }

    @Test
    fun joinTwiceIsOneMember() = runTest {
        remote.me = "captain"
        val team = remote.createTeam(TeamDraft("Margalla Strikers", "MAR", "#1F3FD1").columns())
        remote.me = "me"
        val code = remote.inviteCode(team.id)!!
        teams.joinTeam(code)
        teams.joinTeam(code.lowercase())
        val mine = db.members().observeSquad(team.id).first().filter { it.playerId == "me" }
        assertEquals(1, mine.size)
        assertEquals("active", mine.single().status)
    }

    @Test
    fun anUnknownJoinCodeIsNotFound() = runTest {
        val team = (teams.createTeam(TeamDraft("Margalla Strikers", "MAR", "#1F3FD1")) as Outcome.Ok).value
        assertEquals(Failure.NOT_FOUND, (teams.requestEntry("NOPE-1234", team.id) as Outcome.Failed).failure)
        assertNull(db.entries().observeOfTeams(listOf(team.id)).first().firstOrNull())
    }
}
