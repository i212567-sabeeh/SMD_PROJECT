package com.leaguex.app.data.repo

import android.content.Context
import androidx.annotation.StringRes
import com.leaguex.app.R
import com.leaguex.app.data.Failure
import com.leaguex.app.data.classify
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.AuthRemote
import com.leaguex.app.data.remote.AuthRemoteException
import com.leaguex.app.data.remote.SessionState
import com.leaguex.app.start.Validation
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Why an account action didn't work, as the account screens explain it. */
enum class AuthFailure(@param:StringRes val text: Int) {
    WRONG_DETAILS(R.string.auth_wrong_details),
    EMAIL_TAKEN(R.string.auth_email_taken),
    WEAK_PASSWORD(R.string.auth_weak_password),
    NOT_CONFIRMED(R.string.auth_not_confirmed),
    BAD_CODE(R.string.auth_bad_code),
    TOO_MANY(R.string.auth_too_many),
    OFFLINE(R.string.error_offline),
    SERVER(R.string.error_server),
}

fun AuthFailure.message(context: Context): String = context.getString(text)

sealed interface AuthOutcome {
    data object Ok : AuthOutcome
    data class Failed(val failure: AuthFailure) : AuthOutcome
}

/** Who is signed in on this phone, kept between launches. */
interface SessionStore {
    var userId: String?
}

/** The signed-in account's id in SharedPreferences, beside the picked competition. */
class PrefsSessionStore(context: Context) : SessionStore {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    override var userId: String?
        get() = prefs.getString(KEY, null)
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY) else putString(KEY, value) }.apply()
        }

    private companion object {
        const val KEY = "user_id"
    }
}

/** A session store that lasts as long as the process, for tests. */
class MemorySessionStore : SessionStore {
    override var userId: String? = null
}

/**
 * Accounts: who's signed in, and every way in and out. Who is signed in is remembered on the phone: the Supabase
 * client only knows once its saved session has loaded, and offline it forgets once its hour-long token expires, and
 * neither may lock the person out of what's saved here.
 */
class AuthRepository(
    private val remote: AuthRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val session: SessionStore = MemorySessionStore(),
) {
    /** The signed-in account, or null. */
    val userId: String? get() = session.userId ?: remote.userIdNow()

    /**
     * True when the person is signed in on this phone. Offline, or while the client is still loading, the remembered
     * account counts; online, a session the server has ended signs the person out.
     */
    suspend fun hasSession(): Boolean {
        val state = try {
            if (connectivity.online.value || session.userId == null) remote.sessionState() else SessionState.UNKNOWN
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SessionState.UNKNOWN
        }
        when (state) {
            SessionState.SIGNED_IN -> remote.userIdNow()?.let { session.userId = it }
            SessionState.SIGNED_OUT -> session.userId = null
            SessionState.UNKNOWN -> Unit
        }
        return userId != null
    }

    suspend fun signUp(name: String, email: String, password: String): AuthOutcome =
        call { remote.signUp(name.trim(), clean(email), password) }

    suspend fun confirmEmail(email: String, code: String): AuthOutcome {
        val digits = Validation.code(code) ?: return AuthOutcome.Failed(AuthFailure.BAD_CODE)
        return call { remote.confirmSignUp(clean(email), digits) }.also(::remember)
    }

    suspend fun resendConfirmation(email: String): AuthOutcome = call { remote.resendSignUpCode(clean(email)) }

    suspend fun logIn(email: String, password: String): AuthOutcome = call { remote.logIn(clean(email), password) }.also(::remember)

    suspend fun sendReset(email: String): AuthOutcome = call { remote.sendPasswordReset(clean(email)) }

    suspend fun resetPassword(email: String, code: String, newPassword: String): AuthOutcome {
        val digits = Validation.code(code) ?: return AuthOutcome.Failed(AuthFailure.BAD_CODE)
        return call { remote.resetPassword(clean(email), digits, newPassword) }.also(::remember)
    }

    /** Signs out, and forgets everything the phone kept for this account. */
    suspend fun logOut() {
        try {
            remote.logOut()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Logging out still clears the phone below.
        }
        session.userId = null
        withContext(Dispatchers.IO) { db.clearAllTables() }
    }

    /** After signing in, the phone remembers who it is. */
    private fun remember(outcome: AuthOutcome) {
        if (outcome == AuthOutcome.Ok) remote.userIdNow()?.let { session.userId = it }
    }

    private fun clean(email: String) = email.trim().lowercase()

    private suspend fun call(block: suspend () -> Unit): AuthOutcome {
        if (!connectivity.online.value) return AuthOutcome.Failed(AuthFailure.OFFLINE)
        return try {
            block()
            AuthOutcome.Ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthRemoteException) {
            AuthOutcome.Failed(failureFor(e.code))
        } catch (e: Exception) {
            AuthOutcome.Failed(if (classify(e) == Failure.OFFLINE) AuthFailure.OFFLINE else AuthFailure.SERVER)
        }
    }

    companion object {
        /** The [AuthFailure] for a Supabase Auth error code. */
        fun failureFor(code: String): AuthFailure = when (code) {
            "invalid_credentials" -> AuthFailure.WRONG_DETAILS
            "user_already_exists", "email_exists" -> AuthFailure.EMAIL_TAKEN
            "weak_password" -> AuthFailure.WEAK_PASSWORD
            "email_not_confirmed" -> AuthFailure.NOT_CONFIRMED
            "otp_expired", "otp_disabled" -> AuthFailure.BAD_CODE
            "over_email_send_rate_limit", "over_request_rate_limit" -> AuthFailure.TOO_MANY
            else -> AuthFailure.SERVER
        }
    }
}
