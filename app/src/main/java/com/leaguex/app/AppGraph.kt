package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.AndroidConnectivity
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.Remotes
import com.leaguex.app.data.remote.SupabaseRemotes
import com.leaguex.app.data.repo.AnnouncementRepository
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.repo.NotificationRepository
import com.leaguex.app.data.repo.CompetitionRepository
import com.leaguex.app.data.repo.MatchRepository
import com.leaguex.app.data.repo.PickedCompetition
import com.leaguex.app.data.repo.PrefsSessionStore
import com.leaguex.app.data.repo.PlayerRepository
import com.leaguex.app.data.repo.ProfileRepository
import com.leaguex.app.data.repo.SearchRepository
import com.leaguex.app.data.repo.TeamRepository
import com.leaguex.app.data.sync.SyncProcessor
import com.leaguex.app.data.sync.SyncScheduler
import com.leaguex.app.data.sync.Uploader
import com.leaguex.app.push.FirebaseTopics
import com.leaguex.app.push.TopicSync
import com.leaguex.app.push.Topics
import kotlinx.coroutines.flow.first
import com.leaguex.app.data.images.ImageApi
import com.leaguex.app.data.images.ImageRepository
import com.leaguex.app.data.sync.OutboxItem
import io.ktor.client.HttpClient

/**
 * The app's shared pieces, made once: connectivity, the phone's database, the connections to the backend, and the
 * repositories screens use. Tests make one with fakes instead (TestApp).
 */
class AppGraph(
    val context: Context,
    val connectivity: Connectivity,
    val db: LocalDb,
    val remotes: Remotes,
    /** Asks for the waiting changes to be uploaded (the real app schedules [SyncScheduler]; tests leave it be). */
    val requestSync: () -> Unit = {},
    /** Supabase Storage's web API for pictures (tests can give one with a mock engine). */
    makeImageApi: () -> ImageApi = { ImageApi(HttpClient(), "https://images.invalid", "", { null }) },
) {
    val imageApi: ImageApi by lazy(makeImageApi)

    val auth: AuthRepository by lazy { AuthRepository(remotes.auth, db, connectivity, PrefsSessionStore(context)) }
    val profiles: ProfileRepository by lazy { ProfileRepository(remotes.profiles, db, connectivity, auth, requestSync) }
    val picked: PickedCompetition by lazy { PickedCompetition(context) }
    val competitions: CompetitionRepository by lazy { CompetitionRepository(remotes.league, db, connectivity, auth, picked) }
    val teams: TeamRepository by lazy { TeamRepository(remotes.league, db, connectivity, auth) }
    val matches: MatchRepository by lazy { MatchRepository(remotes.league, db, connectivity, requestSync) }
    val search: SearchRepository by lazy { SearchRepository(remotes.league, db, connectivity) }
    val players: PlayerRepository by lazy { PlayerRepository(remotes.league, remotes.profiles, db, connectivity) }
    val announcements: AnnouncementRepository by lazy { AnnouncementRepository(remotes.league, db, connectivity, auth) }
    val notifications: NotificationRepository by lazy { NotificationRepository(remotes.league, db, connectivity, auth, requestSync) }

    /** Push topics for this phone, kept in step with what the signed-in person follows and wants to hear. */
    val topics: TopicSync by lazy { TopicSync(FirebaseTopics(context), context.getSharedPreferences("push", Context.MODE_PRIVATE)) }

    /** Subscribes to the right push topics (none when signed out, or when the app was built without Firebase). */
    suspend fun syncPushTopics() {
        if (!FirebaseTopics(context).available) return
        val me = auth.userId
        runCatching {
            if (me == null) topics.apply(emptySet())
            else topics.apply(Topics.desired(me, competitions.observeMine().first(), db.prefs().observe(me).first()))
        }
    }

    val images: ImageRepository by lazy { ImageRepository(imageApi, remotes.profiles, db, connectivity, auth, context.filesDir, requestSync) }

    /**
     * Logs out: this phone stops hearing the account's pushes, then everything of the account on the phone goes (its
     * copy of the data, the league picked on Home, a photo still waiting to upload), so the next person starts clean.
     */
    suspend fun logOut() {
        // Offline, Firebase finishes unsubscribing once it's back online.
        runCatching { topics.clear() }
        auth.logOut()
        picked.pick(null)
        images.forgetWaiting()
    }

    /** Uploaders for the kinds of change the core remotes don't cover: a profile photo saved with no signal. */
    val uploaders: Map<String, Uploader> by lazy { mapOf(OutboxItem.PHOTO to images.photoUploader) }
    val sync: SyncProcessor by lazy { SyncProcessor(db, remotes.league, remotes.profiles, remotes.auth, uploaders) }

    companion object {
        fun real(context: Context): AppGraph {
            val remotes = SupabaseRemotes { Backend.client(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) }
            return AppGraph(
                context = context,
                connectivity = AndroidConnectivity(context),
                db = LocalDb.open(context),
                remotes = remotes,
                requestSync = { SyncScheduler.request(context) },
                makeImageApi = { ImageApi(HttpClient(), BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) { remotes.auth.accessToken() } },
            )
        }
    }
}
