package com.leaguex.app.data

import com.leaguex.app.FakeConnectivity
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every backend call returns an [Outcome]; failures are sorted into the few kinds a screen can explain. */
class OutcomeTest {

    @Test
    fun offlineShortCircuits() = runTest {
        val result = attempt(FakeConnectivity(online = false)) { error("never called") }
        assertEquals(Outcome.Failed(Failure.OFFLINE), result)
    }

    @Test
    fun okCarriesTheValue() = runTest {
        assertEquals(Outcome.Ok(3), attempt(FakeConnectivity()) { 3 })
    }

    @Test
    fun ioIsOffline() = runTest {
        val result = attempt(FakeConnectivity()) { throw IOException("no route to host") }
        assertEquals(Failure.OFFLINE, (result as Outcome.Failed).failure)
    }

    @Test
    fun mapsStatusCodes() {
        assertEquals(Failure.NOT_SIGNED_IN, classifyStatus(401, null))
        assertEquals(Failure.NOT_ALLOWED, classifyStatus(403, null))
        assertEquals(Failure.NOT_FOUND, classifyStatus(404, null))
        assertEquals(Failure.CONFLICT, classifyStatus(409, null))
        assertEquals(Failure.INVALID, classifyStatus(400, null))
        assertEquals(Failure.INVALID, classifyStatus(422, null))
        assertEquals(Failure.SERVER, classifyStatus(500, null))
    }

    @Test
    fun tooManyWrongCodesIsItsOwnFailure() {
        // The database answers PT429 (HTTP 429) once an account has tried too many wrong codes.
        assertEquals(Failure.TOO_MANY_TRIES, classifyStatus(429, "PT429"))
        assertEquals(Failure.TOO_MANY_TRIES, classifyStatus(429, null))
    }

    @Test
    fun postgresCodesWin() {
        // Row-level security refusals and duplicate keys come back as 4xx with a Postgres code that says more.
        assertEquals(Failure.NOT_ALLOWED, classifyStatus(400, "42501"))
        assertEquals(Failure.CONFLICT, classifyStatus(400, "23505"))
        assertEquals(Failure.NOT_FOUND, classifyStatus(406, "PGRST116"))
        // request_entry and join_team raise no_data_found for a code that matches nothing.
        assertEquals(Failure.NOT_FOUND, classifyStatus(400, "P0002"))
    }
}
