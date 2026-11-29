package com.leaguex.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.github.jan.supabase.storage.Storage
import kotlinx.serialization.json.Json

/** Builds the one Supabase client the app talks to: accounts, tables, image storage and live updates. */
object Backend {

    /** Thrown when the app was built without the Supabase address or key in local.properties. */
    class NotSetUpException : IllegalStateException("LeagueX was built without its Supabase address and key")

    /** Rows carry columns the app doesn't use (created_at and the like); they're skipped. */
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun client(url: String, key: String): SupabaseClient {
        if (url.isBlank() || key.isBlank()) throw NotSetUpException()
        return createSupabaseClient(supabaseUrl = url, supabaseKey = key) {
            defaultSerializer = KotlinXSerializer(json)
            install(Auth)
            install(Postgrest)
            install(Storage)
            install(Realtime)
        }
    }
}

/** The app's connections to the backend, one per area. Tests swap in fakes. */
interface Remotes {
    val auth: AuthRemote
    val profiles: ProfileRemote
    val league: LeagueRemote
}

/** The real [Remotes], all built on one Supabase client, made the first time one is used. */
class SupabaseRemotes(client: () -> SupabaseClient) : Remotes {
    private val supabase: SupabaseClient by lazy(client)
    private val shared: () -> SupabaseClient = { supabase }

    override val auth: AuthRemote = SupabaseAuthRemote(shared)
    override val profiles: ProfileRemote = SupabaseProfileRemote(shared)
    override val league: LeagueRemote = SupabaseLeagueRemote(shared)
}
