package com.leaguex.app.kit

import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import coil3.asDrawable
import coil3.dispose
import coil3.imageLoader
import coil3.load
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder
import coil3.request.target
import coil3.request.transformations
import coil3.size.Scale
import coil3.size.ViewSizeResolver
import coil3.request.allowHardware
import coil3.transform.CircleCropTransformation
import coil3.transform.RoundedCornersTransformation
import com.leaguex.app.R
import com.leaguex.app.data.images.Bucket
import com.leaguex.app.graph

/**
 * Shows the picture stored at [path] in [bucket] (a GET of its public address; Coil keeps a copy on the phone for
 * offline), fading in, with [placeholder] until it arrives, when it can't be fetched, and when there's no [path].
 */
fun ImageView.show(bucket: Bucket, path: String?, @DrawableRes placeholder: Int) {
    if (path == null) {
        dispose()
        scaleType = ImageView.ScaleType.FIT_XY
        setImageResource(placeholder)
        return
    }
    load(context.graph.images.url(bucket, path)) {
        crossfade(true)
        placeholder(placeholder)
        error(placeholder)
        listener(onSuccess = { _, _ -> scaleType = ImageView.ScaleType.CENTER_CROP })
    }
}

/**
 * Lays the picture at [data] (an address or a file on the phone) over this avatar or crest, cut to a circle when
 * [round] and to rounded corners otherwise; with no [data], the initials or short code show as before. A reused row
 * cancels the picture its last team or person was loading.
 */
fun TextView.picture(data: Any?, round: Boolean) {
    (getTag(R.id.pictureRequest) as? Disposable)?.dispose()
    foreground = null
    if (data == null) return
    val request = ImageRequest.Builder(context)
        .data(data)
        .size(ViewSizeResolver(this))
        .scale(Scale.FILL)
        .allowHardware(false)
        .transformations(if (round) CircleCropTransformation() else RoundedCornersTransformation(resources.displayMetrics.density * CREST_CORNER_DP))
        .target(onSuccess = { image -> foreground = image.asDrawable(resources) })
        .build()
    setTag(R.id.pictureRequest, context.imageLoader.enqueue(request))
}

/** Shows a photo just picked (not uploaded yet) in this round photo slot. */
fun ImageView.showPicked(picture: Any) {
    imageTintList = null
    setPadding(0, 0, 0, 0)
    scaleType = ImageView.ScaleType.CENTER_CROP
    load(picture) {
        crossfade(true)
        transformations(CircleCropTransformation())
    }
}

/** A photo stored at [path] in [bucket], as [picture] takes it. */
fun TextView.picture(bucket: Bucket, path: String?, round: Boolean) =
    picture(path?.let { context.graph.images.url(bucket, it) }, round)

private const val CREST_CORNER_DP = 10f
