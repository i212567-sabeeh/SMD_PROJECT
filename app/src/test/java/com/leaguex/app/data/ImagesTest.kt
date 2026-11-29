package com.leaguex.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.leaguex.app.data.images.Bucket
import com.leaguex.app.data.images.ImageApi
import com.leaguex.app.data.images.Pictures
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** ImageApiTest: pictures go up with a POST to Supabase Storage and come back from their public GET address. */
class ImageApiTest {

    private val requests = mutableListOf<HttpRequestData>()
    private fun api(status: HttpStatusCode = HttpStatusCode.OK) = ImageApi(
        HttpClient(MockEngine { request ->
            requests += request
            if (status == HttpStatusCode.OK) respond("""{"Key":"photos/x"}""") else respondError(status)
        }),
        baseUrl = "https://x.supabase.co",
        apiKey = "sb_publishable_key",
        token = { "jwt-token" },
    )

    @Test
    fun uploadPostsTheJpegIntoTheOwnersFolder() = runTest {
        val jpeg = byteArrayOf(1, 2, 3)
        val path = (api().upload(Bucket.PHOTOS, "u1", jpeg) as Outcome.Ok).value
        assertTrue("stored under the owner: $path", Regex("u1/[0-9a-f-]{36}\\.jpg").matches(path))
        val sent = requests.single()
        assertEquals(HttpMethod.Post, sent.method)
        assertEquals("https://x.supabase.co/storage/v1/object/photos/$path", sent.url.toString())
        assertEquals("Bearer jwt-token", sent.headers["Authorization"])
        assertEquals("sb_publishable_key", sent.headers["apikey"])
        assertEquals("true", sent.headers["x-upsert"])
        assertEquals("image/jpeg", sent.body.contentType?.toString())
        assertArrayEquals(jpeg, (sent.body as OutgoingContent.ByteArrayContent).bytes())
    }

    @Test
    fun aRefusalIsAFailure() = runTest {
        val result = api(HttpStatusCode.Forbidden).upload(Bucket.LOGOS, "u1", byteArrayOf(1))
        assertEquals(Failure.NOT_ALLOWED, (result as Outcome.Failed).failure)
    }

    @Test
    fun urlIsThePublicGetAddress() {
        assertEquals("https://x.supabase.co/storage/v1/object/public/logos/u1/a.jpg", api().url(Bucket.LOGOS, "u1/a.jpg"))
    }
}

/** PicturesTest: photos are shrunk before they go up, keeping their shape. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PicturesTest {

    private fun jpeg(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    private fun size(bytes: ByteArray): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth to options.outHeight
    }

    @Test
    fun aBigPhotoShrinksTo1024() {
        assertEquals(1024 to 683, size(Pictures.shrink(jpeg(3000, 2000))))
    }

    @Test
    fun aSmallPhotoKeepsItsSize() {
        assertEquals(500 to 400, size(Pictures.shrink(jpeg(500, 400))))
    }
}
