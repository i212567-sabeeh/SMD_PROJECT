package com.leaguex.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.data.remote.AuthRemoteException
import com.leaguex.app.data.remote.SupabaseAuthRemote
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SupabaseSignUpTest (M13): with email confirmation on, Supabase answers a sign-up for an email that already has an
 * account with a stand-in user that has no identities, and sends no code; the app says the email is taken instead of
 * waiting for a code that never comes.
 */
@RunWith(AndroidJUnit4::class)
class SupabaseSignUpTest {

    private fun answering(body: String) = SupabaseAuthRemote {
        createSupabaseClient("https://x.supabase.co", "sb_publishable_key") {
            httpEngine = MockEngine { respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json")) }
            install(Auth) {
                autoLoadFromStorage = false
                autoSaveToStorage = false
                alwaysAutoRefresh = false
                enableLifecycleCallbacks = false
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
            }
        }
    }

    @Test
    fun anEmailWithAnAccountSaysSo() {
        val remote = answering(user(identities = "[]"))
        val refused = assertThrows(AuthRemoteException::class.java) { runBlocking { remote.signUp("Zain Abbas", "zain@example.com", "12345678") } }
        assertEquals("user_already_exists", refused.code)
    }

    @Test
    fun aNewEmailSignsUp() = runBlocking {
        answering(user(identities = "[$IDENTITY]")).signUp("Zain Abbas", "zain@example.com", "12345678")
    }

    private fun user(identities: String) = """
        {"id":"11111111-1111-4111-8111-111111111111","aud":"authenticated","role":"","email":"zain@example.com",
         "phone":"","confirmation_sent_at":"2026-11-30T10:00:00Z","app_metadata":{"provider":"email","providers":["email"]},
         "user_metadata":{"full_name":"Zain Abbas"},"identities":$identities,"created_at":"2026-11-30T10:00:00Z",
         "updated_at":"2026-11-30T10:00:00Z","is_anonymous":false}
    """.trimIndent()

    private companion object {
        const val IDENTITY = """{"identity_id":"22222222-2222-4222-8222-222222222222","id":"11111111-1111-4111-8111-111111111111",
            "user_id":"11111111-1111-4111-8111-111111111111","identity_data":{"email":"zain@example.com","email_verified":false,
            "sub":"11111111-1111-4111-8111-111111111111"},"provider":"email","last_sign_in_at":"2026-11-30T10:00:00Z",
            "created_at":"2026-11-30T10:00:00Z","updated_at":"2026-11-30T10:00:00Z","email":"zain@example.com"}"""
    }
}
