package com.leaguex.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Accounts on the backend: sign up and confirm with an emailed code, log in, reset a password with a code, log out. */
/** What the accounts client knows about its saved session right now. */
enum class SessionState {
    SIGNED_IN,

    /** No session at all, or the server ended it (its refresh token was refused). */
    SIGNED_OUT,

    /** Still loading, or it couldn't refresh (offline): the person may well still be signed in. */
    UNKNOWN,
}

interface AuthRemote {
    /** The signed-in account, once the saved session has loaded; null when no one is signed in. */
    suspend fun currentUserId(): String?

    /** The signed-in account right now, without waiting. */
    fun userIdNow(): String?

    suspend fun signUp(name: String, email: String, password: String)
    suspend fun confirmSignUp(email: String, code: String)
    suspend fun resendSignUpCode(email: String)
    suspend fun logIn(email: String, password: String)
    suspend fun sendPasswordReset(email: String)
    suspend fun resetPassword(email: String, code: String, newPassword: String)
    suspend fun logOut()

    /** Gets a fresh session when the saved one has expired. */
    suspend fun refreshSession()

    /** The signed-in session's access token, for calls made without the Supabase client (image uploads). */
    suspend fun accessToken(): String?

    /** The saved session's state, waiting a few seconds at most for it to load. */
    suspend fun sessionState(): SessionState
}

/** A refusal from the accounts server, by its error code (for example "invalid_credentials"). */
class AuthRemoteException(val code: String, message: String? = null) : Exception(message ?: code)

class SupabaseAuthRemote(private val client: () -> SupabaseClient) : AuthRemote {

    private val auth get() = client().auth

    override suspend fun currentUserId(): String? {
        auth.awaitInitialization()
        return auth.currentUserOrNull()?.id
    }

    override fun userIdNow(): String? = runCatching { auth.currentUserOrNull()?.id }.getOrNull()

    override suspend fun signUp(name: String, email: String, password: String) = refusals {
        val user = auth.signUpWith(Email) {
            this.email = email
            this.password = password
            data = buildJsonObject { put("full_name", name) }
        }
        // With email confirmation on, Supabase answers an email that already has an account with a stand-in user that
        // has no identities, and sends no code (so nobody can learn which emails have accounts). Say the email is taken
        // instead of waiting for a code that never comes.
        if (user?.identities?.isEmpty() == true) throw AuthRemoteException("user_already_exists")
    }

    override suspend fun confirmSignUp(email: String, code: String) = refusals {
        auth.verifyEmailOtp(type = OtpType.Email.SIGNUP, email = email, token = code)
    }

    override suspend fun resendSignUpCode(email: String) = refusals {
        auth.resendEmail(OtpType.Email.SIGNUP, email)
    }

    override suspend fun logIn(email: String, password: String) = refusals {
        auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    override suspend fun sendPasswordReset(email: String) = refusals { auth.resetPasswordForEmail(email) }

    override suspend fun resetPassword(email: String, code: String, newPassword: String) = refusals {
        auth.verifyEmailOtp(type = OtpType.Email.RECOVERY, email = email, token = code)
        auth.updateUser { password = newPassword }
    }

    override suspend fun logOut() {
        // Offline, the server can't be told; the session on the phone is cleared either way.
        try {
            auth.signOut()
        } catch (e: Exception) {
            auth.clearSession()
        }
    }

    override suspend fun refreshSession() {
        auth.refreshCurrentSession()
    }

    override suspend fun sessionState(): SessionState {
        withTimeoutOrNull(3_000) { auth.awaitInitialization() }
        return when (auth.sessionStatus.value) {
            is SessionStatus.Authenticated -> SessionState.SIGNED_IN
            is SessionStatus.NotAuthenticated -> SessionState.SIGNED_OUT
            else -> SessionState.UNKNOWN
        }
    }

    override suspend fun accessToken(): String? {
        auth.awaitInitialization()
        return auth.currentAccessTokenOrNull()
    }

    /** Turns the accounts server's refusals into [AuthRemoteException]s carrying their error code. */
    private suspend fun refusals(block: suspend () -> Any?) {
        try {
            block()
        } catch (e: AuthRestException) {
            throw AuthRemoteException(e.errorCode?.value ?: e.error, e.message)
        }
    }
}
