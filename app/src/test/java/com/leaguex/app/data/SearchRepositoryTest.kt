package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.FakeLeagueRemote
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.remote.likePattern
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

    @Test
    fun blankIsEmpty() = runTest {
        remote.failure = IllegalStateException("a blank search mustn't reach the backend")
        val results = SearchRepository(remote, db, FakeConnectivity(online = true)).search("   ")
        assertTrue(results.leagues.isEmpty() && results.teams.isEmpty() && results.players.isEmpty())
    }
}
