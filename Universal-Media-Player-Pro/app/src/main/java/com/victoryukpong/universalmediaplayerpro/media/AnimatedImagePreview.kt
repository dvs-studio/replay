package com.victoryukpong.universalmediaplayerpro.media

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Platform animation starter for GIF / animated WebP on API 28+.
 * APNG is deliberately not labelled supported here; integrate and test a dedicated
 * APNG decoder before exposing animated APNG thumbnails as a completed feature.
 */
@Composable
fun AnimatedImagePreview(source: android.net.Uri, modifier: Modifier = Modifier) {
    AndroidView(modifier = modifier, factory = { context ->
        ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    val sourceImage = ImageDecoder.createSource(context.contentResolver, source)
                    val drawable = ImageDecoder.decodeDrawable(sourceImage)
                    setImageDrawable(drawable)
                    (drawable as? Animatable)?.start()
                } catch (_: Exception) {
                    setImageURI(source)
                }
            } else {
                setImageURI(source)
            }
        }
    }, update = { image ->
        (image.drawable as? Animatable)?.start()
    })
}
