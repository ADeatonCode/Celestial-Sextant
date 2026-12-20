package com.example.ui.components

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Keeps up to 6 already-loaded pictures in memory so they don't have to reload from scratch.
private object DrawableBitmapCache {
    private val cache = LruCache<Long, ImageBitmap>(6)

    fun get(resId: Int, maxDimPx: Int): ImageBitmap? =
        cache.get((resId.toLong() shl 32) or (maxDimPx.toLong() and 0xFFFFFFFFL))

    fun put(resId: Int, maxDimPx: Int, bitmap: ImageBitmap) {
        cache.put((resId.toLong() shl 32) or (maxDimPx.toLong() and 0xFFFFFFFFL), bitmap)
    }
}

// Shrinks a big picture down to a safe size so the app stays fast and doesn't run out of memory.
private fun decodeSampledDrawable(
    resources: Resources,
    @DrawableRes resId: Int,
    maxDimensionPx: Int
): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(resources, resId, bounds)
    var sampleSize = 1
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    while (largest / (sampleSize * 2) >= maxDimensionPx) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
    }
    return BitmapFactory.decodeResource(resources, resId, decodeOpts)?.asImageBitmap()
}

/**
 * Loads big pictures in the background (so the screen never freezes) and remembers them for later.
 */
@Composable
fun AsyncDrawableImage(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
    maxDimensionPx: Int = 1080
) {
    val context = LocalContext.current
    val cached = DrawableBitmapCache.get(resId, maxDimensionPx)
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, resId, maxDimensionPx) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) {
                decodeSampledDrawable(context.resources, resId, maxDimensionPx)
            }
            if (decoded != null) {
                DrawableBitmapCache.put(resId, maxDimensionPx, decoded)
                value = decoded
            }
        }
    }

    val ready = bitmap
    if (ready != null) {
        Image(
            bitmap = ready,
            contentDescription = contentDescription,
            contentScale = contentScale,
            alpha = alpha,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier)
    }
}
