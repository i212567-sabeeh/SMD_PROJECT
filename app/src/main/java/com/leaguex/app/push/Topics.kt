package com.leaguex.app.push

import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.leaguex.app.data.repo.MyCompetition
import com.leaguex.app.data.repo.Role
import com.leaguex.app.data.rows.PrefsRec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** The kinds of push a competition sends, as the database names their topics. */
enum class PushKind(val key: String) {
    REMINDERS("reminders"),
    SCORES("scores"),
    SCHEDULE("schedule"),
    NEWS("news"),

    /** Announcements for captains only. */
    CAPTAINS("captains"),
}

/**
 * Push topics. A competition's pushes go to "c_<id>_<kind>"; a person's own ("u_<id>") carry only a generic text,
 * because anyone could listen to a topic — the details stay in the app, behind the database's access rules.
 */
object Topics {
    fun competition(id: String, kind: PushKind): String = "c_${id}_${kind.key}"

    fun user(id: String): String = "u_$id"

    /** What [me] should hear: each competition they're part of, by the kinds they want, and their own topic. */
    fun desired(me: String, mine: List<MyCompetition>, prefs: PrefsRec?): Set<String> {
        val p = prefs ?: PrefsRec(me)
        val kinds = buildList {
            if (p.reminders) add(PushKind.REMINDERS)
            if (p.scores) add(PushKind.SCORES)
            if (p.schedule) add(PushKind.SCHEDULE)
            if (p.announcements) add(PushKind.NEWS)
        }
        return buildSet {
            add(user(me))
            for (m in mine) {
                kinds.forEach { add(competition(m.competition.id, it)) }
                if (m.role == Role.CAPTAIN && p.announcements) add(competition(m.competition.id, PushKind.CAPTAINS))
            }
        }
    }
}

/** Subscribing to push topics (Firebase in the app, a fake in tests). */
interface TopicClient {
    suspend fun subscribe(topic: String)
    suspend fun unsubscribe(topic: String)
}

/** Firebase Cloud Messaging's topics; nothing at all when the app was built without google-services.json. */
class FirebaseTopics(private val context: Context) : TopicClient {
    private val messaging: FirebaseMessaging? get() = if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseMessaging.getInstance()

    val available: Boolean get() = messaging != null

    override suspend fun subscribe(topic: String) {
        messaging?.subscribeToTopic(topic)?.await()
    }

    override suspend fun unsubscribe(topic: String) {
        messaging?.unsubscribeFromTopic(topic)?.await()
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        if (error != null) cont.resumeWithException(error) else cont.resume(task.result)
    }
}

/**
 * Keeps the phone's topic subscriptions in step with what it should hear: subscribes to what's missing, drops what's
 * extra, and remembers the set it reached (in [store]) so the next run only sends the difference.
 */
class TopicSync(private val client: TopicClient, private val store: SharedPreferences) {

    fun current(): Set<String> = store.getStringSet(KEY, emptySet()).orEmpty().toSet()

    suspend fun apply(desired: Set<String>) {
        val have = current().toMutableSet()
        try {
            for (topic in desired - have) {
                client.subscribe(topic)
                have += topic
            }
            for (topic in have - desired) {
                client.unsubscribe(topic)
                have -= topic
            }
        } finally {
            // What got done is kept even when the connection drops halfway.
            store.edit().putStringSet(KEY, have).apply()
        }
    }

    /**
     * Drops every topic, giving up after [timeoutMillis]: offline, Firebase can't confirm until the connection
     * returns (it still finishes then). True when everything was dropped in time.
     */
    suspend fun clear(timeoutMillis: Long = 3_000): Boolean = withTimeoutOrNull(timeoutMillis) { apply(emptySet()) } != null

    private companion object {
        const val KEY = "topics"
    }
}
