package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.FakeLeagueRemote
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.remote.likePattern
import com.leaguex.app.data.repo.SearchFilters
import com.leaguex.app.data.repo.SearchRepository
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** SearchRepositoryTest: leagues, teams and players by name, from the backend or, offline, from the phone. */
@RunWith(AndroidJUnit4::class)
class SearchRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = LocalDb.inMemory(context)
    private val remote = FakeLeagueRemote()

    @Test
    fun findsUrduAndIgnoresCase() = runTest {
        val search = SearchRepository(remote, db, FakeConnectivity(online = false))
        db.teams().upsert(TeamRec("t1", "مارگلہ سٹرائیکرز", "MRG", captainId = "p1"), TeamRec("t2", "Margalla Strikers", "MAR", captainId = "p2"))
        db.competitions().upsert(CompetitionRec("c1", name = "Islamabad Futsal League", organizerId = "o1"))
        db.people().upsert(ProfileRec("p1", fullName = "Zain Abbas"))

        assertEquals(listOf("t1"), search.search("مارگلہ").teams.map { it.id })
        assertEquals(listOf("t2"), search.search("  marg ").teams.map { it.id })
        assertEquals(listOf("c1"), search.search("FUTSAL").leagues.map { it.id })
        assertEquals(listOf("p1"), search.search("zain").players.map { it.id })
    }

    @Test
    fun escapesWildcards() {
        assertEquals("%50\\%\\_%", likePattern("50%_"))
        assertEquals("%a\\\\b%", likePattern("a\\b"))
    }

    @Test
    fun onlineSearchKeepsWhatItFoundForOffline() = runTest {
        remote.teams["t9"] = TeamRec("t9", "Rawal Lions", "RAW", captainId = "p9")
        val search = SearchRepository(remote, db, FakeConnectivity(online = true))
        assertEquals(listOf("t9"), search.search("rawal").teams.map { it.id })
        val offline = SearchRepository(remote, db, FakeConnectivity(online = false))
        assertEquals(listOf("t9"), offline.search("lions").teams.map { it.id })
    }

    /** Place filters narrow leagues and players; a position is about players only; teams have no place, so drop out. */
    @Test
    fun filtersNarrowWhatThePhoneFinds() = runTest {
        val search = SearchRepository(remote, db, FakeConnectivity(online = false))
        db.competitions().upsert(
            CompetitionRec("c1", name = "Lahore Futsal League", organizerId = "o1", province = "Punjab", city = "Lahore"),
            CompetitionRec("c2", name = "Karachi Futsal League", organizerId = "o1", province = "Sindh", city = "Karachi"),
        )
        db.teams().upsert(TeamRec("t1", "Futsal Kings", "FKS", captainId = "p1"))
        db.people().upsert(
            ProfileRec("p1", fullName = "Zain Abbas", positions = listOf("Forward"), province = "Punjab", city = "Lahore"),
            ProfileRec("p2", fullName = "Hamza Ali", positions = listOf("Defender"), province = "Punjab", city = "Lahore"),
            ProfileRec("p3", fullName = "Usman Tariq", positions = listOf("Forward", "Winger"), province = "Sindh", city = "Karachi"),
        )

        val lahore = search.search("futsal", SearchFilters(province = "Punjab", city = "Lahore"))
        assertEquals(listOf("c1"), lahore.leagues.map { it.id })
        assertTrue("teams have no place, so a place filter leaves them out", lahore.teams.isEmpty())

        val forwards = search.search("", SearchFilters(positions = setOf("Forward")))
        assertEquals(setOf("p1", "p3"), forwards.players.map { it.id }.toSet())
        assertTrue("a position is about players", forwards.leagues.isEmpty() && forwards.teams.isEmpty())

        val lahoreForwards = search.search("  ", SearchFilters(city = "Lahore", positions = setOf("Forward", "Goalkeeper")))
        assertEquals(listOf("p1"), lahoreForwards.players.map { it.id })
    }

    @Test
    fun filtersGoToTheBackend() = runTest {
        remote.competitions["c1"] = CompetitionRec("c1", name = "Lahore Futsal League", organizerId = "o1", province = "Punjab", city = "Lahore")
        remote.competitions["c2"] = CompetitionRec("c2", name = "Karachi Futsal League", organizerId = "o1", province = "Sindh", city = "Karachi")
        remote.profiles["p1"] = ProfileRec("p1", fullName = "Zain Abbas", positions = listOf("Forward", "Winger"), province = "Punjab", city = "Lahore")
        remote.profiles["p2"] = ProfileRec("p2", fullName = "Hamza Ali", positions = listOf("Defender"), province = "Punjab", city = "Lahore")
        val search = SearchRepository(remote, db, FakeConnectivity(online = true))

        assertEquals(listOf("c2"), search.search("league", SearchFilters(city = "Karachi")).leagues.map { it.id })
        assertEquals(listOf("p1"), search.search("", SearchFilters(positions = setOf("Winger", "Goalkeeper"))).players.map { it.id })
    }

    @Test
    fun exactTeamCodesAreSearchableOnlineAndFromTheCache() = runTest {
        remote.teams["t1"] = TeamRec("t1", "Rawal Lions", "R4L", captainId = "p1")
        remote.teams["t2"] = TeamRec("t2", "Capital United", "R4LA", captainId = "p2")
        val connectivity = FakeConnectivity(online = true)
        val search = SearchRepository(remote, db, connectivity)

        assertEquals(listOf("t1"), search.search("  r4l  ").teams.map { it.id })
        connectivity.state.value = false
        assertEquals(listOf("t1"), search.search("R4L").teams.map { it.id })
    }

    @Test
    fun cityAndPositionFilterOnlineAndCachedResults() = runTest {
        val connectivity = FakeConnectivity(online = true)
        val search = SearchRepository(remote, db, connectivity)
        remote.competitions["c1"] = CompetitionRec("c1", name = "United", city = "Lahore", organizerId = "me")
        remote.teams["t1"] = TeamRec("t1", "United", "UNI", captainId = "p1")
        remote.profiles["p1"] = ProfileRec("p1", "United", listOf("Forward"), city = "Lahore")
        remote.profiles["p2"] = ProfileRec("p2", "United", listOf("Defender"), city = "Lahore")
        remote.profiles["p3"] = ProfileRec("p3", "United", listOf("Forward"), city = "Karachi")
        search.search("United")

        val cityResults = search.search("", city = "Lahore")
        val positionResults = search.search("United", city = "Lahore", position = "Forward")
        assertEquals(listOf("c1"), cityResults.leagues.map { it.id })
        assertTrue(cityResults.teams.isEmpty())
        assertEquals(setOf("p1", "p2"), cityResults.players.map { it.id }.toSet())
        assertEquals(listOf("p1"), positionResults.players.map { it.id })
        assertTrue(positionResults.leagues.isEmpty())

        connectivity.state.value = false
        val cached = search.search("", city = "Lahore")
        assertEquals(cityResults.copy(players = emptyList()), cached.copy(players = emptyList()))
        assertEquals(cityResults.players.toSet(), cached.players.toSet())
        assertEquals(positionResults, search.search("United", city = "Lahore", position = "Forward"))
    }

    @Test
    fun blankIsEmpty() = runTest {
        remote.failure = IllegalStateException("a blank search mustn't reach the backend")
        val results = SearchRepository(remote, db, FakeConnectivity(online = true)).search("   ")
        assertTrue(results.leagues.isEmpty() && results.teams.isEmpty() && results.players.isEmpty())
    }
}
