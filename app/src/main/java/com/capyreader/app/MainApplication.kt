package com.capyreader.app

import android.app.Application
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.capyreader.app.common.AndroidLogging
import com.capyreader.app.integrations.webdav.WebDavBackupScheduler
import com.capyreader.app.preferences.AppPreferences
import com.capyreader.app.transfers.AutomaticBackupScheduler
import com.capyreader.app.ui.widget.HeadlinesWidgetReceiver
import com.capyreader.app.ui.widget.SpotlightWidgetReceiver
import com.google.android.material.color.DynamicColors
import com.jocmp.capy.logging.CapyLog
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin
import java.io.File

class MainApplication : Application(), SingletonImageLoader.Factory {
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            CapyLog.error("app_startup", throwable)
        }
    )

    override fun onCreate() {
        super.onCreate()
        CapyLog.install(AndroidLogging())
        DynamicColors.applyToActivitiesIfAvailable(this)

        startKoin {
            androidContext(this@MainApplication)
            workManagerFactory()
            setupCommonModules()
        }

        if (get<AppPreferences>().isLoggedIn) {
            loadAccountModules()
            appScope.launch {
                kotlinx.coroutines.delay(2_000)
                get<AutomaticBackupScheduler>().initialize()
                get<WebDavBackupScheduler>().initialize()
            }
        }

        loadWidgetPreview()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache").toOkioPath())
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { get<OkHttpClient>() }))
                add(AnimatedImageDecoder.Factory())
                add(SvgDecoder.Factory())
                add(VideoFrameDecoder.Factory())
            }
            .build()
    }

    /**
     * [Docs](https://developer.android.com/develop/ui/compose/glance/generated-previews)
     * On Android 17 the underlying `setWidgetPreview` binder call throws when the
     * receiver isn't a registered AppWidget provider in the current profile (e.g. a
     * private/workspace), which would otherwise crash the app on launch.
     * See https://issuetracker.google.com/issues/488125748
     */
    private fun loadWidgetPreview() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            appScope.launch {
                kotlinx.coroutines.delay(2_500)
                val manager = GlanceAppWidgetManager(applicationContext)

                try {
                    manager.setWidgetPreviews(HeadlinesWidgetReceiver::class)
                    manager.setWidgetPreviews(SpotlightWidgetReceiver::class)
                } catch (e: IllegalArgumentException) {
                    CapyLog.error("widget_preview", e)
                }
            }
        }
    }
}
