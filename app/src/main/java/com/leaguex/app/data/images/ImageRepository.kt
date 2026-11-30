package com.leaguex.app.data.images

import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.ProfileChange
import com.leaguex.app.data.remote.ProfileRemote
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.data.sync.Uploader
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Photos, logos and banners: shrunk on the phone, uploaded with [ImageApi], and shown from their public address
 * (Coil keeps a copy on the phone, so a picture seen once still shows offline). A profile photo taken with no signal
 * is kept on the phone and uploads with the other waiting changes.
 */
class ImageRepository(
    private val api: ImageApi,
    private val profiles: ProfileRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
    private val filesDir: File,
    private val requestSync: () -> Unit,
) {
    fun url(bucket: Bucket, path: String): String = api.url(bucket, path)

    private suspend fun shrink(picture: ByteArray): ByteArray? = withContext(Dispatchers.Default) {
        runCatching { Pictures.shrink(picture) }.getOrNull()
    }

    /** Shrinks [picture] and uploads it into the signed-in person's folder of [bucket]: its stored path, or why not. */
    suspend fun upload(bucket: Bucket, picture: ByteArray): Outcome<String> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        val jpeg = shrink(picture) ?: return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) { api.put(bucket, me, jpeg) }
    }

    /**
     * Makes [picture] the signed-in person's photo: uploaded now when there's a connection (Ok(true)), or kept on the
     * phone to upload later (Ok(false)). [label] and [detail] describe the wait on Sync status.
     */
    suspend fun setMyPhoto(picture: ByteArray, label: String, detail: String): Outcome<Boolean> {
        val me = auth.userId ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        val jpeg = shrink(picture) ?: return Outcome.Failed(Failure.INVALID)
        val sent = attempt(connectivity) { save(me, api.put(Bucket.PHOTOS, me, jpeg)) }
        if (sent is Outcome.Ok) return Outcome.Ok(true)
        if ((sent as Outcome.Failed).failure != Failure.OFFLINE) return sent

        val file = File(filesDir, "waiting/${UUID.randomUUID()}.jpg")
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeBytes(jpeg)
        }
        // A newer photo replaces one still waiting.
        waitingPhoto(me)?.delete()
        db.outbox().deleteSupersededOf(OutboxItem.PHOTO, me)
        db.outbox().upsert(OutboxItem(kind = OutboxItem.PHOTO, payload = file.path, label = label, detail = detail, entityId = me))
        requestSync()
        return Outcome.Ok(false)
    }

    /** Deletes photos still waiting to upload, on logging out: they belong to the account that took them. */
    fun forgetWaiting() {
        File(filesDir, "waiting").deleteRecursively()
    }

    /** The photo [me] took with no signal that's still waiting to upload, to show meanwhile. */
    suspend fun waitingPhoto(me: String): File? =
        db.outbox().ofKind(OutboxItem.PHOTO).lastOrNull { it.entityId == me }?.let { File(it.payload) }?.takeIf { it.exists() }

    private suspend fun save(me: String, path: String) {
        profiles.update(me, ProfileChange(photoPath = path))
        db.profiles().get(me)?.let { db.profiles().upsert(it.copy(photoPath = path)) }
    }

    /** Uploads a photo kept with no signal, then makes it the profile photo. */
    val photoUploader = Uploader { item ->
        val me = requireNotNull(item.entityId)
        val file = File(item.payload)
        if (file.exists()) {
            save(me, api.put(Bucket.PHOTOS, me, withContext(Dispatchers.IO) { file.readBytes() }))
            file.delete()
        }
    }
}
