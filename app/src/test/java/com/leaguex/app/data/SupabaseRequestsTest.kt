package com.leaguex.app.data

import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.SupabaseLeagueRemote
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SupabaseRequestsTest: the rows the app inserts, as the real Supabase client sends them. Postgres turns an explicit
 * null into a refusal for a column that is NOT NULL with a default, so those columns must be left out.
 */
class SupabaseRequestsTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val remote = SupabaseLeagueRemote {
        createSupabaseClient("https://x.supabase.co", "sb_publishable_key") {
            defaultSerializer = KotlinXSerializer(Backend.json)
            httpEngine = MockEngine { request ->
                sent += request
                respond("[]", HttpStatusCode.Created, headersOf("Content-Type", "application/json"))
            }
            install(Postgrest)
        }
    }

    private fun body(request: HttpRequestData): JsonObject {
        val text = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        val json = Json.parseToJsonElement(text)
        return (json as? JsonArray)?.single()?.jsonObject ?: json.jsonObject
    }

    @Test
    fun anInviteSendsOnlyTheColumnsItSets() = runTest {
        remote.invite("t1", "p1")
        val row = body(sent.single())
        assertEquals(setOf("team_id", "player_id", "status"), row.keys)
        assertFalse("joined_at has a default", "joined_at" in sent.single().url.encodedQuery)
    }

    /** Search filters become PostgREST filters: any of the positions, the province and the city; a blank name isn't one. */
    @Test
    fun searchFiltersBecomeQueryParameters() = runTest {
        remote.searchProfiles("", listOf("Winger", "Forward"), "Punjab", "Lahore", 20)
        val query = java.net.URLDecoder.decode(sent.single().url.encodedQuery, "UTF-8")
        org.junit.Assert.assertTrue(query, query.contains("positions=ov.{Winger,Forward}"))
        org.junit.Assert.assertTrue(query, query.contains("province=eq.Punjab"))
        org.junit.Assert.assertTrue(query, query.contains("city=eq.Lahore"))
        assertFalse(query, query.contains("full_name"))

        remote.searchCompetitions("futsal", null, "Karachi", 20)
        val leagues = java.net.URLDecoder.decode(sent.last().url.encodedQuery, "UTF-8")
        org.junit.Assert.assertTrue(leagues, leagues.contains("city=eq.Karachi") && leagues.contains("name=ilike.%futsal%"))
        assertFalse(leagues, leagues.contains("province"))
    }

    /** A knockout round with a bye: every row sends the same columns, since PostgREST refuses a batch whose rows differ. */
    @Test
    fun aRoundWithAByeSendsRowsWithTheSameColumns() = runTest {
        remote.insertMatches(
            listOf(
                com.leaguex.app.data.repo.NewMatch(100, "t1", null, null, null).columns("c1"),
                com.leaguex.app.data.repo.NewMatch(101, "t2", "t3", "2026-12-05T12:00:00Z", "Court 1").columns("c1"),
            ),
        )
        val text = (sent.single().body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        val rows = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
        assertEquals(rows[0].keys, rows[1].keys)
        assertEquals("\"finished\"", rows[0]["status"].toString())
        assertEquals("\"scheduled\"", rows[1]["status"].toString())
        assertEquals(kotlinx.serialization.json.JsonNull, rows[0]["away_team_id"])
    }

    @Test
    fun addingATeamSendsOnlyTheColumnsItSets() = runTest {
        remote.addTeam("c1", "t1")
        val row = body(sent.single())
        assertEquals(setOf("competition_id", "team_id", "status"), row.keys)
        assertFalse("requested_at has a default", "requested_at" in sent.single().url.encodedQuery)
    }

    @Test
    fun teamSearchCombinesNameAndExactCodeForCodeShapedQueries() = runTest {
        remote.searchTeams(" r4l ", 20)
        val params = sent.single().url.parameters
        val filters = params["or"].orEmpty()
        assertTrue(filters.contains("name.ilike.%r4l%"))
        assertTrue(filters.contains("short_code.eq.R4L"))
        assertEquals("20", params["limit"])
    }

    @Test
    fun teamNameSearchWithPunctuationUsesTheNameFilter() = runTest {
        remote.searchTeams("A,B", 20)
        val params = sent.single().url.parameters
        assertEquals(null, params["or"])
        assertEquals("ilike.%A,B%", params["name"])
    }
}
