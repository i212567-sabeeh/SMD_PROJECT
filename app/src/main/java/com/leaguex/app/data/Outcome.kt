package com.leaguex.app.data

import android.content.Context
import androidx.annotation.StringRes
import com.leaguex.app.R
import com.leaguex.app.data.net.Connectivity
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** What a call to the backend came to: its value, or a [Failure] a screen can explain. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>

    /** [detail] is the server's own text, for logs; screens show [Failure.message]. */
    data class Failed(val failure: Failure, val detail: String? = null) : Outcome<Nothing>
}

/** The kinds of failure a person needs told apart. */
enum class Failure(@param:StringRes val text: Int) {
    OFFLINE(R.string.error_offline),
    NOT_SIGNED_IN(R.string.error_not_signed_in),
    NOT_ALLOWED(R.string.error_not_allowed),
    NOT_FOUND(R.string.error_not_found),
    CONFLICT(R.string.error_conflict),
    INVALID(R.string.error_invalid),
    SERVER(R.string.error_server),
}

fun Failure.message(context: Context): String = context.getString(text)

/** The value, or null when the call failed. */
fun <T> Outcome<T>.valueOrNull(): T? = (this as? Outcome.Ok)?.value

/**
 * Runs [block] against the backend. Offline, it doesn't try; otherwise any exception becomes a [Failure]. A
 * cancelled coroutine stays cancelled.
 */
suspend fun <T> attempt(connectivity: Connectivity, block: suspend () -> T): Outcome<T> {
    if (!connectivity.online.value) return Outcome.Failed(Failure.OFFLINE)
    return try {
        Outcome.Ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Outcome.Failed(classify(e), e.message)
    }
}

/** The [Failure] an exception from the backend amounts to. */
fun classify(e: Throwable): Failure = when (e) {
    is HttpRequestException, is IOException -> Failure.OFFLINE
    is PostgrestRestException -> classifyStatus(e.statusCode, e.code)
    is RestException -> classifyStatus(e.statusCode, null)
    is NoSuchElementException -> Failure.NOT_FOUND
    else -> Failure.SERVER
}

/**
 * The [Failure] for an HTTP [status], where a Postgres error [code] says more: 42501 is a row-level security refusal,
 * 23505 a duplicate key, PGRST116 a single row that wasn't there, and P0002 a join or invite code that matches nothing.
 */
fun classifyStatus(status: Int, code: String?): Failure = when {
    code == "42501" -> Failure.NOT_ALLOWED
    code == "23505" -> Failure.CONFLICT
    code == "PGRST116" || code == "P0002" -> Failure.NOT_FOUND
    status == 401 -> Failure.NOT_SIGNED_IN
    status == 403 -> Failure.NOT_ALLOWED
    status == 404 -> Failure.NOT_FOUND
    status == 409 -> Failure.CONFLICT
    status == 400 || status == 422 -> Failure.INVALID
    else -> Failure.SERVER
}
