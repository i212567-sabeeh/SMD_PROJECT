package com.leaguex.app.data.images

import com.leaguex.app.data.BackendRefusal
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.classify
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.isSuccess
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The Supabase Storage buckets: profile photos, team logos and league banners. */
enum class Bucket(val id: String) { PHOTOS("photos"), LOGOS("logos"), BANNERS("banners") }

/**
 * Pictures on Supabase Storage over its web API: a JPEG goes up with a POST into the uploader's own folder (the
 * storage rules allow nothing else), and anyone can GET it back from its public address.
 */
class ImageApi(
    private val http: HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val token: suspend () -> String?,
) {
    /** Uploads [jpeg] into [ownerId]'s folder of [bucket] and returns its stored path, "{ownerId}/{uuid}.jpg". */
    suspend fun upload(bucket: Bucket, ownerId: String, jpeg: ByteArray): Outcome<String> = try {
        Outcome.Ok(put(bucket, ownerId, jpeg))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Outcome.Failed(classify(e), e.message)
    }

    /** As [upload], throwing what went wrong (an IOException, or a [BackendRefusal] with the HTTP status). */
    suspend fun put(bucket: Bucket, ownerId: String, jpeg: ByteArray): String {
        val path = "$ownerId/${UUID.randomUUID()}.jpg"
        val response = http.post("$baseUrl/storage/v1/object/${bucket.id}/$path") {
            header(HttpHeaders.Authorization, "Bearer ${token() ?: apiKey}")
            header("apikey", apiKey)
            header("x-upsert", "true")
            setBody(ByteArrayContent(jpeg, ContentType.Image.JPEG))
        }
        if (!response.status.isSuccess()) throw BackendRefusal(response.status.value, message = runCatching { response.bodyAsText() }.getOrNull())
        return path
    }

    /** The public GET address of the picture stored at [path] in [bucket]. */
    fun url(bucket: Bucket, path: String): String = "$baseUrl/storage/v1/object/public/${bucket.id}/$path"
}
