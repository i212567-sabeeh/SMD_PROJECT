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
