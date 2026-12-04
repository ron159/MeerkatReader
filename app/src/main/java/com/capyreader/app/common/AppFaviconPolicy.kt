package com.capyreader.app.common

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import coil3.imageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.jocmp.capy.accounts.FaviconPolicy
import java.io.ByteArrayOutputStream

class AppFaviconPolicy(private val context: Context) : FaviconPolicy {
    override suspend fun load(url: String): String? {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(64, 64)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .httpHeaders(NetworkHeaders.Builder().set("Cache-Control", "no-cache").build())
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
        val image = result.image
        val scale = (64.0 / maxOf(1, image.width, image.height)).coerceAtMost(1.0)
        val bitmap = image.toBitmap(
            width = (image.width * scale).toInt().coerceIn(1, 64),
            height = (image.height * scale).toInt().coerceIn(1, 64),
        )
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return null
        return "data:image/png;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }
}
