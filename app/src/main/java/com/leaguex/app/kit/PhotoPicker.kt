package com.leaguex.app.kit

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.leaguex.app.R
import com.leaguex.app.databinding.SheetPhotoBinding
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gets a picture from the camera (written to the cache through the app's FileProvider) or from the gallery (the
 * system photo picker, which needs no permission), and hands over its bytes. Make it while the screen is created.
 */
class PhotoPicker(private val activity: ComponentActivity, private val onPicked: (ByteArray) -> Unit) {
    private var cameraFile: File? = null

    private val camera = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = cameraFile
        if (taken && file != null) read(Uri.fromFile(file), file)
    }

    private val gallery = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) read(uri, null)
    }

    fun takePhoto() {
        val file = File(activity.cacheDir, "camera/${UUID.randomUUID()}.jpg").apply { parentFile?.mkdirs() }
        cameraFile = file
        camera.launch(FileProvider.getUriForFile(activity, "${activity.packageName}.files", file))
    }

    fun chooseFromGallery() {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun read(uri: Uri, cached: File?) {
        activity.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { cached?.readBytes() ?: activity.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                    .also { cached?.delete() }
            }
            if (bytes != null) onPicked(bytes)
        }
    }

    /** 53 Photo upload / Pick: Take photo, Choose from gallery and, when there's an [onRemove], Remove. */
    fun showSheet(title: Int, onRemove: (() -> Unit)? = null) {
        val sheet = SheetPhotoBinding.inflate(activity.layoutInflater)
        sheet.head.sheetTitle.setText(title)
        sheet.take.bind(R.drawable.ic_photo_camera, activity.getString(R.string.photo_take))
        sheet.gallery.bind(R.drawable.ic_photo_library, activity.getString(R.string.photo_gallery))
        sheet.remove.bind(R.drawable.ic_delete, activity.getString(R.string.photo_remove), danger = true)
        sheet.remove.root.visibility = if (onRemove != null) android.view.View.VISIBLE else android.view.View.GONE
        val dialog = activity.showSheet(sheet.root)
        sheet.take.root.setOnClickListener {
            dialog.dismiss()
            takePhoto()
        }
        sheet.gallery.root.setOnClickListener {
            dialog.dismiss()
            chooseFromGallery()
        }
        sheet.remove.root.setOnClickListener {
            dialog.dismiss()
            onRemove?.invoke()
        }
    }
}
