package com.capyreader.app.ui.articles

import android.content.Context
import androidx.collection.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object FaviconColorCache {
    private data class ColorPair(val light: Color, val dark: Color)

    private val cache = LruCache<String, ColorPair>(MAX_ENTRIES)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ColorPair?>>()

    fun getCached(url: String, isDark: Boolean): Color? {
        val pair = cache[url] ?: return null
        return if (isDark) pair.dark else pair.light
    }

    suspend fun getColor(url: String, context: Context, isDark: Boolean): Color? {
        cache[url]?.let { return if (isDark) it.dark else it.light }

        val existing = inFlight[url]
        if (existing != null) {
            val pair = existing.await() ?: return null
            return if (isDark) pair.dark else pair.light
        }

        val deferred = CompletableDeferred<ColorPair?>()
        val raced = inFlight.putIfAbsent(url, deferred)
        if (raced != null) {
            val pair = raced.await() ?: return null
            return if (isDark) pair.dark else pair.light
        }

        val pair = try {
            extractColors(url, context)?.also { cache.put(url, it) }
        } finally {
            inFlight.remove(url, deferred)
        }
        deferred.complete(pair)

        return pair?.let { if (isDark) it.dark else it.light }
    }

    private suspend fun extractColors(url: String, context: Context): ColorPair? {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(Size(64, 64))
            .allowHardware(false)
            .build()

        val bitmap = context.imageLoader.execute(request).image?.toBitmap() ?: return null
        val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }

        val darkSwatch = palette.lightVibrantSwatch
            ?: palette.vibrantSwatch
            ?: palette.lightMutedSwatch
            ?: palette.dominantSwatch
            ?: return null

        val lightSwatch = palette.darkVibrantSwatch
            ?: palette.vibrantSwatch
            ?: palette.darkMutedSwatch
            ?: palette.dominantSwatch
            ?: return null

        return ColorPair(
            dark = clampLightness(darkSwatch.rgb, min = MIN_DARK_LIGHTNESS),
            light = clampLightness(lightSwatch.rgb, max = MAX_LIGHT_LIGHTNESS),
        )
    }

    private fun clampLightness(
        rgb: Int,
        min: Float = 0f,
        max: Float = 1f,
    ): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rgb, hsl)
        hsl[2] = hsl[2].coerceIn(min, max)

        return Color(ColorUtils.HSLToColor(hsl))
    }

    private const val MAX_ENTRIES = 200
    private const val MIN_DARK_LIGHTNESS = 0.8f
    private const val MAX_LIGHT_LIGHTNESS = 0.35f
}
