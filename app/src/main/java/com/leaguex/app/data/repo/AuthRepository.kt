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

/** Accounts: who's signed in, and every way in and out. */
class AuthRepository(
    private val remote: AuthRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
) {
    /** The signed-in account, or null. */
    val userId: String? get() = remote.userIdNow()

    /** True when a saved session signs the person straight in. */
    suspend fun hasSession(): Boolean = try {
        remote.currentUserId() != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    suspend fun signUp(name: String, email: String, password: String): AuthOutcome =
        call { remote.signUp(name.trim(), clean(email), password) }

    suspend fun confirmEmail(email: String, code: String): AuthOutcome {
        val digits = Validation.code(code) ?: return AuthOutcome.Failed(AuthFailure.BAD_CODE)
        return call { remote.confirmSignUp(clean(email), digits) }
    }

    suspend fun resendConfirmation(email: String): AuthOutcome = call { remote.resendSignUpCode(clean(email)) }

    suspend fun logIn(email: String, password: String): AuthOutcome = call { remote.logIn(clean(email), password) }

    suspend fun sendReset(email: String): AuthOutcome = call { remote.sendPasswordReset(clean(email)) }

    suspend fun resetPassword(email: String, code: String, newPassword: String): AuthOutcome {
        val digits = Validation.code(code) ?: return AuthOutcome.Failed(AuthFailure.BAD_CODE)
        return call { remote.resetPassword(clean(email), digits, newPassword) }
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
        withContext(Dispatchers.IO) { db.clearAllTables() }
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
