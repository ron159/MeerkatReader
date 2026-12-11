package com.capyreader.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewAssetLoader.AssetsPathHandler
import androidx.webkit.WebViewAssetLoader.ResourcesPathHandler
import com.capyreader.app.articleimages.ArticleImagePathHandler
import com.capyreader.app.articleimages.ArticleImageStore
import com.capyreader.app.common.WebViewInterface
import okhttp3.OkHttpClient

val LocalArticleWebViewPool = staticCompositionLocalOf<ArticleWebViewPool?> { null }

internal class PooledWebView(
    val webView: WebView,
    val client: AccompanistWebViewClient,
    val webViewInterface: WebViewInterface,
)

@Stable
class ArticleWebViewPool {
    private var idle: PooledWebView? = null
    private var activeCount: Int = 0
    private var destroyed: Boolean = false

    fun warmUp(
        context: Context,
        httpClient: OkHttpClient,
        articleImageStore: ArticleImageStore,
    ) {
        if (destroyed || idle != null || activeCount > 0) {
            return
        }
        idle = create(context, httpClient, articleImageStore)
    }

    internal fun acquire(
        context: Context,
        httpClient: OkHttpClient,
        articleImageStore: ArticleImageStore,
    ): PooledWebView {
        activeCount += 1
        val existing = idle
        if (existing != null && !destroyed) {
            idle = null
            (existing.webView.parent as? ViewGroup)?.removeView(existing.webView)
            return existing
        }
        return create(context, httpClient, articleImageStore)
    }

    internal fun release(pooled: PooledWebView) {
        activeCount = (activeCount - 1).coerceAtLeast(0)
        pooled.webViewInterface.clearCallbacks()
        pooled.client.onOpenLink = {}
        pooled.client.pageUrl = null
        pooled.webView.setOnScrollChangeListener(null)
        pooled.webView.setOnTouchListener(null)
        pooled.webView.stopLoading()
        (pooled.webView.parent as? ViewGroup)?.removeView(pooled.webView)

        if (destroyed || idle != null) {
            destroyWebView(pooled.webView)
            return
        }

        pooled.webView.scrollTo(0, 0)
        pooled.webView.evaluateJavascript(
            "document.getElementById('article-body-content')?.replaceChildren();",
            null,
        )
        idle = pooled
    }

    fun destroy() {
        destroyed = true
        idle?.let {
            idle = null
            destroyWebView(it.webView)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(
        context: Context,
        httpClient: OkHttpClient,
        articleImageStore: ArticleImageStore,
    ): PooledWebView {
        val webViewInterface = WebViewInterface()
        val client = AccompanistWebViewClient(
            assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", AssetsPathHandler(context))
                .addPathHandler("/res/", ResourcesPathHandler(context))
                .addPathHandler("/article-images/", ArticleImagePathHandler(articleImageStore))
                .build(),
            onOpenLink = {},
            httpClient = httpClient,
        )

        val webView = WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                mediaPlaybackRequiresUserGesture = false
                domStorageEnabled = true
            }
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false

            setOnLongClickListener {
                hitTestResult.type == SRC_ANCHOR_TYPE
            }

            addJavascriptInterface(webViewInterface, WebViewInterface.INTERFACE_NAME)
            setBackgroundColor(Color.TRANSPARENT)
            webViewClient = client
        }

        return PooledWebView(
            webView = webView,
            client = client,
            webViewInterface = webViewInterface,
        )
    }

    private fun destroyWebView(webView: WebView) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.removeJavascriptInterface(WebViewInterface.INTERFACE_NAME)
        webView.destroy()
    }
}
