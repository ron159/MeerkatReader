package com.capyreader.app.common

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import coil3.annotation.DelicateCoilApi
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@OptIn(DelicateCoilApi::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AppFaviconPolicyTest {
    @Test
    fun refreshLoadsNewImageAtSameAddressAndRejectsNonImages() = runBlocking {
        val context = RuntimeEnvironment.getApplication() as Application
        fun png(color: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().apply {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)
            }.toByteArray()
        }
        var bytes = png(Color.RED)
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Cache-Control", "max-age=86400")
                .body(bytes.toResponseBody()).build()
        }.build()
        val loader = ImageLoader.Builder(context).components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
        }.build()
        SingletonImageLoader.setUnsafe(loader)
        try {
            val policy = AppFaviconPolicy(context)
            val url = "https://fixture.invalid/icon.png"
            val first = policy.load(url)
            assertNotNull(first)
            bytes = png(Color.BLUE)
            val second = policy.load(url)
            assertNotNull(second)
            assertNotEquals(first, second)
            bytes = "unavailable".toByteArray()
            assertNull(policy.load(url))
            assertEquals(3, requests)
        } finally {
            SingletonImageLoader.reset()
            loader.shutdown()
        }
    }
}
