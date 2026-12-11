package com.jocmp.capy.accounts.local

import com.jocmp.capy.AccountDelegate
import com.jocmp.capy.AccountPreferences
import com.jocmp.capy.ArticleAutomation
import com.jocmp.capy.ArticleAutomationArticle
import com.jocmp.capy.ArticleFilter
import com.jocmp.capy.Feed
import com.jocmp.capy.accounts.AddFeedResult
import com.jocmp.capy.accounts.FeedOption
import com.jocmp.capy.common.ContentFormatter
import com.jocmp.capy.common.TimeHelpers.nowUTC
import com.jocmp.capy.common.TimeHelpers.published
import com.jocmp.capy.common.transactionWithErrorHandling
import com.jocmp.capy.db.Database
import com.jocmp.capy.logging.CapyLog
import com.jocmp.capy.persistence.ArticleImageRecords
import com.jocmp.capy.persistence.ArticleRecords
import com.jocmp.capy.persistence.EnclosureRecords
import com.jocmp.capy.persistence.FeedRecords
import com.jocmp.capy.persistence.TaggingRecords
import com.jocmp.feedfinder.DefaultFeedFinder
import com.jocmp.feedfinder.FeedFinder
import com.jocmp.rssparser.model.RssItem
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.UnknownHostException
import java.time.ZonedDateTime
import com.jocmp.feedfinder.parser.Feed as ParserFeed

internal class LocalAccountDelegate(
    private val database: Database,
    private val httpClient: OkHttpClient,
    private val feedFinder: FeedFinder = DefaultFeedFinder(httpClient),
    private val preferences: AccountPreferences,
) : AccountDelegate {
    private val feedRecords = FeedRecords(database)
    private val articleRecords = ArticleRecords(database)
    private val articleImageRecords = ArticleImageRecords(database)
    private val taggingRecords = TaggingRecords(database)
    private val enclosureRecords = EnclosureRecords(database)
    private val articleAutomation = ArticleAutomation(database, preferences)

    override suspend fun refresh(filter: ArticleFilter, cutoffDate: ZonedDateTime?): Result<Unit> {
        when (filter) {
            is ArticleFilter.Feeds -> refreshFeedFilter(filter, cutoffDate = cutoffDate)
            is ArticleFilter.Folders -> refreshFolderFilter(filter, cutoffDate = cutoffDate)
            else -> refreshArticleFilter(cutoffDate)
        }
        preferences.touchLastRefreshedAt()

        return Result.success(Unit)
    }

    override suspend fun addFeed(
        url: String,
        title: String?,
        folderTitles: List<String>?
    ): AddFeedResult {
        try {
            val response = feedFinder.find(url = url)

            val feeds = response.getOrDefault(emptyList())

            if (feeds.isEmpty()) {
                val exception = response.exceptionOrNull()
                CapyLog.warn(
                    tag("find"),
                    data = mapOf(
                        "error_type" to exception?.javaClass.toString(),
                        "error_message" to exception?.message,
                        "feed_url" to url
                    )
                )

                if (exception != null && exception is UnknownHostException) {
                    return AddFeedResult.connectionError()
                }

                return AddFeedResult.feedNotFound()
            }

            if (feeds.size > 1) {
                val choices = feeds.map {
                    FeedOption(feedURL = it.feedURL.toString(), title = it.name)
                }

                return AddFeedResult.MultipleChoices(choices)
            } else {
                val resultFeed = feeds.first()
                upsertFeed(resultFeed, title = title)

                val feed = feedRecords.find(id = resultFeed.feedURL.toString())

                return if (feed != null) {
                    upsertFolders(feed, folderTitles)
                    saveArticles(resultFeed.items, cutoffDate = null, feed = feed)

                    AddFeedResult.Success(feed)
                } else {
                    AddFeedResult.saveFailure()
                }
            }
        } catch (e: UnknownHostException) {
            CapyLog.error(tag("find"), e)
            return AddFeedResult.networkError()
        }
    }

    override suspend fun updateFeed(
        feed: Feed,
        title: String,
        folderTitles: List<String>,
    ): Result<Feed> {
        feedRecords.update(
            feedID = feed.id,
            title = title,
        )

        val taggingIDsToDelete = taggingRecords.findFeedTaggingsToDelete(
            feed = feed,
            excludedTaggingNames = folderTitles
        )

        upsertFolders(feed, folderTitles = folderTitles)

        taggingRecords.deleteTaggings(taggingIDsToDelete)

        val updatedFeed =
            feedRecords.find(feed.id) ?: return Result.failure(Throwable("Feed not found"))

        return Result.success(updatedFeed)
    }

    override suspend fun updateFolder(oldTitle: String, newTitle: String): Result<Unit> {
        // no-op
        return Result.success(Unit)
    }

    override suspend fun createPage(url: String): Result<Unit> {
        throw UnsupportedOperationException()
    }


    override suspend fun deletePage(articleID: String): Result<Unit> {
        database.articlesQueries.deletePageByID(articleID)
        return Result.success(Unit)
    }

    override suspend fun addStar(articleIDs: List<String>): Result<Unit> {
        return Result.success(Unit)
    }

    override suspend fun removeStar(articleIDs: List<String>): Result<Unit> {
        return Result.success(Unit)
    }

    override suspend fun addSavedSearch(articleID: String, savedSearchID: String): Result<Unit> {
        return Result.failure(UnsupportedOperationException("Labels not supported"))
    }

    override suspend fun removeSavedSearch(articleID: String, savedSearchID: String): Result<Unit> {
        return Result.failure(UnsupportedOperationException("Labels not supported"))
    }

    override suspend fun createSavedSearch(name: String): Result<String> {
        return Result.failure(UnsupportedOperationException("Labels not supported"))
    }

    override suspend fun markRead(articleIDs: List<String>): Result<Unit> {
        return Result.success(Unit)
    }

    override suspend fun markUnread(articleIDs: List<String>): Result<Unit> {
        return Result.success(Unit)
    }

    override suspend fun removeFeed(feed: Feed): Result<Unit> {
        val ids = taggingRecords.findFeedTaggingsToDelete(feed = feed)
        taggingRecords.deleteTaggings(ids)

        return Result.success(Unit)
    }

    override suspend fun removeFolder(folderTitle: String): Result<Unit> {
        // no-op
        return Result.success(Unit)
    }

    private suspend fun refreshFeeds(feeds: List<Feed>, cutoffDate: ZonedDateTime?) {
        val gate = Semaphore(MAX_CONCURRENT_FETCHES)
        coroutineScope {
            feeds.forEach { feed ->
                launch {
                    gate.withPermit {
                        refreshFeed(feed, cutoffDate = cutoffDate)
                    }
                }
            }
        }
    }

    private suspend fun refreshArticleFilter(cutoffDate: ZonedDateTime?) {
        val feeds = feedRecords.feeds().firstOrNull()?.filterNot { it.isReadLater } ?: return

        refreshFeeds(feeds, cutoffDate = cutoffDate)
    }

    private suspend fun refreshFolderFilter(
        filter: ArticleFilter.Folders,
        cutoffDate: ZonedDateTime?
    ) {
        val folder = feedRecords.findFolder(title = filter.folderTitle) ?: return

        refreshFeeds(folder.feeds, cutoffDate = cutoffDate)
    }

    private suspend fun refreshFeedFilter(
        filter: ArticleFilter.Feeds,
        cutoffDate: ZonedDateTime?
    ) {
        val feed = feedRecords.find(id = filter.feedID) ?: return

        refreshFeed(feed, cutoffDate = cutoffDate)
    }

    private suspend fun refreshFeed(feed: Feed, cutoffDate: ZonedDateTime?) {
        try {
            val conditionalGet = feedRecords.findConditionalGet(feed.id)

            val result = feedFinder.fetch(
                url = feed.feedURL,
                conditionalGet = conditionalGet,
            ).getOrElse { throw it }

            val refreshedAt = nowUTC().toEpochSecond()
            val channel = result.channel

            if (channel == null) {
                CapyLog.debug("refresh_feed_skip", mapOf("id" to feed.id))
                return
            }

            val feedURL = feed.feedURL.toHttpUrlOrNull()
            database.feedsQueries.updateLocalIconSource(
                siteURL = channel.link?.takeIf { it.isNotBlank() }?.let { feedURL?.resolve(it)?.toString() },
                iconURL = channel.image?.url?.takeIf { it.isNotBlank() }?.let { feedURL?.resolve(it)?.toString() },
                feedID = feed.id,
            )

            val itunesImageURL = channel.itunesChannelData?.image

            if (itunesImageURL != null) {
                database.feedsQueries.updateItunesImage(
                    itunesImageURL = itunesImageURL,
                    feedID = feed.id,
                )
            }

            saveArticles(channel.items, cutoffDate = cutoffDate, feed = feed)

            feedRecords.updateConditionalGet(
                feedID = feed.id,
                conditionalGet = result.conditionalGet,
                refreshedAt = refreshedAt,
            )

            CapyLog.debug("refresh_feed_complete", mapOf("id" to feed.id))
        } catch (e: Throwable) {
            CapyLog.error("refresh", e)
        }
    }

    private fun saveArticles(
        items: List<RssItem>,
        feed: Feed,
        cutoffDate: ZonedDateTime?,
        updatedAt: ZonedDateTime = nowUTC()
    ) {
        if (items.isEmpty()) return

        val cutoffEpoch = cutoffDate?.toEpochSecond()
        val prepared = items.mapNotNull { item ->
            val publishedAt = published(item.pubDate, fallback = updatedAt).toEpochSecond()
            if (cutoffEpoch != null && publishedAt <= cutoffEpoch) {
                return@mapNotNull null
            }

            val parsedItem = ParsedItem(
                item,
                siteURL = feed.siteURL
            )
            val id = parsedItem.id ?: return@mapNotNull null
            val contentHTML = parsedItem.contentHTML
            val summary = parsedItem.summary
            val automation = articleAutomation.evaluate(
                ArticleAutomationArticle(
                    title = parsedItem.title,
                    author = parsedItem.author,
                    summary = summary,
                    contentHTML = contentHTML,
                    feedTitle = feed.title,
                    feedURL = feed.feedURL,
                )
            )

            PreparedLocalArticle(
                id = id,
                item = item,
                parsedItem = parsedItem,
                publishedAt = publishedAt,
                summary = summary,
                contentHTML = contentHTML,
                automation = automation,
            )
        }

        if (prepared.isEmpty()) return

        val existingIDs = articleRecords
            .existingArticleIDs(prepared.map { it.id })
            .toMutableSet()

        val imageRefsByID = HashMap<String, List<com.jocmp.capy.articles.ArticleImageRef>>()
        prepared.forEach { entry ->
            if (!entry.automation.mute && entry.id !in existingIDs) {
                imageRefsByID[entry.id] = articleImageRecords.extractRefs(
                    contentHTML = entry.contentHTML,
                    articleURL = entry.parsedItem.url,
                    siteURL = feed.siteURL,
                )
            }
        }

        database.transactionWithErrorHandling {
            prepared.forEach { entry ->
                val parsedItem = entry.parsedItem
                val automation = entry.automation

                if (automation.mute) {
                    articleAutomation.logMatches(
                        articleID = entry.id,
                        result = automation,
                        matchedAt = updatedAt,
                    )
                    articleAutomation.clearMutedArticle(entry.id)
                    return@forEach
                }

                val isNewArticle = existingIDs.add(entry.id)
                val enclosureType = parsedItem.enclosures.firstOrNull()?.type

                database.articlesQueries.create(
                    id = entry.id,
                    feed_id = feed.id,
                    title = parsedItem.title,
                    author = entry.item.author,
                    content_html = entry.contentHTML,
                    url = parsedItem.url,
                    summary = entry.summary,
                    extracted_content_url = null,
                    image_url = parsedItem.imageURL,
                    published_at = entry.publishedAt,
                    enclosure_type = enclosureType,
                )

                imageRefsByID[entry.id]?.let { refs ->
                    articleImageRecords.replaceArticleRefs(
                        articleID = entry.id,
                        refs = refs,
                    )
                }

                articleRecords.createStatus(
                    articleID = entry.id,
                    updatedAt = updatedAt,
                    read = false
                )

                if (isNewArticle) {
                    articleAutomation.applyLocalActions(
                        articleID = entry.id,
                        result = automation,
                        updatedAt = updatedAt,
                    )
                }

                parsedItem.enclosures.forEach {
                    enclosureRecords.create(
                        url = it.url.toString(),
                        type = it.type,
                        articleID = entry.id,
                        itunesDurationSeconds = it.itunesDurationSeconds?.toString(),
                        itunesImage = it.itunesImage,
                    )
                }
            }
        }
    }

    private data class PreparedLocalArticle(
        val id: String,
        val item: RssItem,
        val parsedItem: ParsedItem,
        val publishedAt: Long,
        val summary: String?,
        val contentHTML: String?,
        val automation: com.jocmp.capy.ArticleAutomationResult,
    )

    private fun upsertFeed(
        feed: ParserFeed,
        title: String?,
    ) {
        val feedURL = feed.feedURL.toString()

        val feedTitle = if (title.isNullOrBlank()) {
            feed.name
        } else {
            title
        }

        database.feedsQueries.upsert(
            id = feedURL,
            subscription_id = feedURL,
            title = feedTitle,
            feed_url = feedURL,
            site_url = feed.siteURL?.toString(),
            favicon_url = feed.faviconURL?.toString(),
            priority = null,
            itunes_image_url = feed.itunesImageURL,
            read_later = false,
        )
    }

    private fun upsertFolders(feed: Feed, folderTitles: List<String>?) {
        folderTitles ?: return

        database.transactionWithErrorHandling {
            folderTitles.forEach { folderTitle ->
                taggingRecords.upsert(
                    id = "${feed.id}:$folderTitle",
                    feedID = feed.id,
                    name = folderTitle
                )
            }
        }
    }

    companion object {
        private fun tag(path: String) = "$TAG.$path"

        private const val TAG = "local"

        private const val MAX_CONCURRENT_FETCHES = 4
    }
}

internal val RssItem.contentHTML: String?
    get() {
        val currentContent = content.orEmpty().ifBlank {
            description.orEmpty()
        }

        if (currentContent.isBlank()) {
            return null
        }

        return currentContent
    }

internal val RssItem.summary: String?
    get() = description?.let {
        if (it.isBlank()) {
            return null
        }

        return ContentFormatter.summary(it)
    }
