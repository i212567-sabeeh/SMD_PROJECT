package com.leaguex.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.FakeAuthRemote
import com.leaguex.app.FakeConnectivity
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.repo.AuthFailure
import com.leaguex.app.data.repo.AuthOutcome
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.rows.ProfileRec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val remote = FakeAuthRemote()
    private val connectivity = FakeConnectivity()
    private val db = LocalDb.inMemory(context)
    private val repo = AuthRepository(remote, db, connectivity)

    @Test
    fun mapsSupabaseErrorCodes() = runTest {
        val cases = mapOf(
            "invalid_credentials" to AuthFailure.WRONG_DETAILS,
            "user_already_exists" to AuthFailure.EMAIL_TAKEN,
            "email_exists" to AuthFailure.EMAIL_TAKEN,
            "weak_password" to AuthFailure.WEAK_PASSWORD,
            "email_not_confirmed" to AuthFailure.NOT_CONFIRMED,
            "otp_expired" to AuthFailure.BAD_CODE,
            "over_email_send_rate_limit" to AuthFailure.TOO_MANY,
            "over_request_rate_limit" to AuthFailure.TOO_MANY,
            "something_new" to AuthFailure.SERVER,
        )
        for ((code, failure) in cases) {
            remote.failWith = code
            assertEquals(code, AuthOutcome.Failed(failure), repo.logIn("a@b.co", "12345678"))
        }
    }

    @Test
    fun offlineLogInDoesNotCallTheServer() = runTest {
        connectivity.state.value = false
        assertEquals(AuthOutcome.Failed(AuthFailure.OFFLINE), repo.logIn("a@b.co", "12345678"))
        assertEquals(emptyList<String>(), remote.calls)
    }

    @Test
    fun signUpTrimsTheNameAndEmail() = runTest {
        assertEquals(AuthOutcome.Ok, repo.signUp("  Usman Tariq ", " Usman@Example.com ", "12345678"))
        assertEquals(listOf("signUp Usman Tariq usman@example.com"), remote.calls)
    }

    @Test
    fun resetPasswordCleansTheCode() = runTest {
        assertEquals(AuthOutcome.Ok, repo.resetPassword("a@b.co", "123 456", "newpass12"))
        assertEquals(listOf("resetPassword a@b.co 123456"), remote.calls)
    }

    @Test
    fun aMalformedCodeIsABadCodeWithoutAsking() = runTest {
        assertEquals(AuthOutcome.Failed(AuthFailure.BAD_CODE), repo.confirmEmail("a@b.co", "12"))
        assertEquals(emptyList<String>(), remote.calls)
    }

    @Test
    fun logOutEmptiesThePhonesCopy() = runTest {
        db.profiles().upsert(ProfileRec("u1", "Usman Tariq"))
        repo.logOut()
        assertNull(db.profiles().get("u1"))
        assertEquals(listOf("logOut"), remote.calls)
    }
}
