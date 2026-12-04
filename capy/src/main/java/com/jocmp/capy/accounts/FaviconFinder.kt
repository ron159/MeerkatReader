package com.jocmp.capy.accounts

import com.jocmp.capy.BrowserHeadersInterceptor
import com.jocmp.capy.Feed
import com.jocmp.capy.common.await
import com.jocmp.capy.common.baseURL
import com.jocmp.capy.common.optionalURL
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URL

class FaviconFinder(
    httpClient: OkHttpClient,
    private val faviconPolicy: FaviconPolicy,
    userAgent: () -> String = { "" },
    acceptLanguage: String = "",
) {
    private val client = httpClient.newBuilder()
        .addInterceptor(BrowserHeadersInterceptor(userAgent, acceptLanguage)).build()

    suspend fun find(url: URL): String? {
        val request = Request.Builder().url(url).cacheControl(CacheControl.FORCE_NETWORK).build()
        var base = url.toString()
        val document = try {
            client.newCall(request).await().use { response ->
                base = response.request.url.toString()
                val body = response.body
                if (response.isSuccessful && body.contentType()?.subtype == "html") {
                    val bytes = response.peekBody(512 * 1024L).bytes()
                    Jsoup.parse(bytes.inputStream(), body.contentType()?.charset()?.name(), base)
                } else null
            }
        } catch (_: IOException) {
            null
        }
        return load(document, base)
    }

    internal suspend fun parse(html: String, baseURL: String): String? =
        load(Jsoup.parse(html, baseURL), baseURL)

    private suspend fun load(document: Document?, base: String): String? {
        val links = document?.select("link[rel~=icon]")?.map { it.attr("abs:href") }.orEmpty()
        val fallback = base.toHttpUrlOrNull()?.resolve("/favicon.ico")?.toString()
        return (links.filter { it.toHttpUrlOrNull() != null }.distinct().take(8) + listOfNotNull(fallback))
            .distinct().firstNotNullOfOrNull { faviconPolicy.load(it) }
    }

    companion object {
        fun siteURL(site: String?, feed: String): URL? =
            optionalURL(site)?.takeIf { site?.toHttpUrlOrNull() != null }
                ?: optionalURL(feed)?.baseURL()?.takeIf { feed.toHttpUrlOrNull() != null }

        fun siteURL(feed: Feed): URL? = siteURL(feed.siteURL, feed.feedURL)
    }
}
