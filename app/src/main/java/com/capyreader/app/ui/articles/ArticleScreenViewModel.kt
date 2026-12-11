package com.capyreader.app.ui.articles

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.capyreader.app.R
import com.capyreader.app.ai.ArticleAiAction
import com.capyreader.app.ai.ArticleAiRepository
import com.capyreader.app.ai.ArticleAiRuleWorker
import com.capyreader.app.articleimages.ArticleImageCacheCleaner
import com.capyreader.app.articleimages.ArticleImageDownloader
import com.capyreader.app.articleimages.ArticleImagePreloader
import com.capyreader.app.articleimages.ArticleImageStore
import com.capyreader.app.common.isOnWifi
import com.capyreader.app.common.toast
import com.capyreader.app.integrations.wallabag.WallabagArticleExporter
import com.capyreader.app.integrations.wallabag.WallabagExportWorker
import com.capyreader.app.notifications.NotificationHelper
import com.capyreader.app.offline.ArticleOfflinePackageDownloader
import com.capyreader.app.offline.ArticleOfflinePackageWorker
import com.capyreader.app.preferences.AfterReadAllBehavior
import com.capyreader.app.preferences.AppPreferences
import com.capyreader.app.preferences.ArticleListVerticalSwipe
import com.capyreader.app.transfers.AutomaticBackupScheduler
import com.capyreader.app.ui.articles.feeds.AngleRefreshState
import com.capyreader.app.ui.components.SearchState
import com.capyreader.app.ui.widget.WidgetUpdater
import com.capyreader.app.refresher.FeedIconWorker
import com.jocmp.capy.Account
import com.jocmp.capy.Article
import com.jocmp.capy.ArticleAutomationRule
import com.jocmp.capy.ArticleFilter
import com.jocmp.capy.ArticleOfflinePackageState
import com.jocmp.capy.ArticleRuleAction
import com.jocmp.capy.ArticleRuleField
import com.jocmp.capy.ArticleStatus
import com.jocmp.capy.ArticleStatus.UNREAD
import com.jocmp.capy.Feed
import com.jocmp.capy.Folder
import com.jocmp.capy.MarkRead
import com.jocmp.capy.SavedSearch
import com.jocmp.capy.articles.ArticleContent
import com.jocmp.capy.articles.CachedArticleImage
import com.jocmp.capy.articles.SidebarItem
import com.jocmp.capy.common.UnauthorizedError
import com.jocmp.capy.common.launchIO
import com.jocmp.capy.common.launchUI
import com.jocmp.capy.common.withIOContext
import com.jocmp.capy.common.withUIContext
import com.jocmp.capy.countToday
import com.jocmp.capy.logging.CapyLog
import com.jocmp.capy.persistence.ArticleFullContentRecords
import com.jocmp.capy.persistence.ArticleImageRecords
import com.jocmp.capy.persistence.ArticleIntegrationExportRecord
import com.jocmp.capy.persistence.ArticleOfflinePackageRecord
import com.jocmp.capy.persistence.ArticleRuleMatchRecord
import com.jocmp.capy.persistence.ArticleRuleMatchRecords
import com.jocmp.capy.preferences.getAndSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class ArticleAiPreviewState(
    val isLoading: Boolean = false,
    val result: String? = null,
    val error: String? = null,
    val isCached: Boolean = false,
)

data class ArticleAiDigestState(
    val isLoading: Boolean = false,
    val result: String? = null,
    val error: String? = null,
)

data class AutomationHistoryState(
    val articleTitle: String = "",
    val records: List<ArticleRuleMatchRecord> = emptyList(),
) {
    val isOpen: Boolean
        get() = articleTitle.isNotBlank()
}

@OptIn(ExperimentalCoroutinesApi::class)
class ArticleScreenViewModel(
    private val account: Account,
    private val appPreferences: AppPreferences,
    private val application: Application,
    private val notificationHelper: NotificationHelper,
    private val articleImageRecords: ArticleImageRecords,
    private val articleImagePreloader: ArticleImagePreloader,
    private val articleImageDownloader: ArticleImageDownloader,
    private val articleImageStore: ArticleImageStore,
    private val articleImageCacheCleaner: ArticleImageCacheCleaner,
    private val articleFullContentRecords: ArticleFullContentRecords,
    private val articleAiRepository: ArticleAiRepository,
    private val articleOfflinePackageDownloader: ArticleOfflinePackageDownloader,
    private val wallabagArticleExporter: WallabagArticleExporter,
    private val enqueueWallabagExport: () -> Unit = {
        WallabagExportWorker.enqueue(application.applicationContext)
    },
    private val articleRuleMatchRecords: ArticleRuleMatchRecords? = null,
    private val automaticBackupScheduler: AutomaticBackupScheduler? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val syncFlushInterval: Duration? = SYNC_FLUSH_INTERVAL,
) : AndroidViewModel(application) {
    private var refreshJob: Job? = null

    private var fullContentJob: Job? = null
    private val fullContentGeneration = AtomicLong()

    private var aiSummaryPreviewJob: Job? = null

    private var wallabagExportStateJob: Job? = null

    private var preloadJob: Job? = null

    val preloadedArticles = mutableStateMapOf<String, Article>()

    val aiSummaryPreviews = mutableStateMapOf<String, ArticleAiPreviewState>()

    val offlinePackageRecords = mutableStateMapOf<String, ArticleOfflinePackageRecord>()

    val wallabagExportRecords = mutableStateMapOf<String, ArticleIntegrationExportRecord>()

    var aiDigestState by mutableStateOf(ArticleAiDigestState())
        private set

    var automationHistoryState by mutableStateOf(AutomationHistoryState())
        private set

    val isAiSummaryPreviewLoading: Boolean
        get() = aiSummaryPreviews.values.any { it.isLoading }

    var refreshSkipReason by mutableStateOf<RefreshSkipReason?>(null)
        private set

    fun clearRefreshSkipReason() {
        refreshSkipReason = null
    }

    private val _filter = MutableStateFlow(appPreferences.filter.get())
    val filter = _filter.asStateFlow()

    val listSwipeBottom =
        appPreferences.articleListOptions.swipeBottom.stateIn(viewModelScope)

    private val _searchQuery = MutableStateFlow("")

    private val _searchState = MutableStateFlow(SearchState.INACTIVE)

    private var _article by mutableStateOf<Article?>(null)

    private val _refreshAllState = MutableStateFlow(AngleRefreshState.STOPPED)

    val refreshAllState: Flow<AngleRefreshState>
        get() = _refreshAllState

    var refreshingAll by mutableStateOf(false)
        private set

    var isPullToRefreshing by mutableStateOf(false)
        private set

    var refreshInitialized by mutableStateOf(false)
        private set

    private var _scrollHighWaterMark by mutableIntStateOf(-1)

    val scrollHighWaterMark: Int
        get() = _scrollHighWaterMark

    val markReadOnScrollEnabled: Boolean
        get() = appPreferences.articleListOptions.markReadOnScroll.get()

    val articlesSince = MutableStateFlow<OffsetDateTime>(OffsetDateTime.now())

    private var _showUnauthorizedMessage by mutableStateOf(UnauthorizedMessageState.HIDE)

    val sortOrder = appPreferences.articleListOptions.sortOrder.stateIn(viewModelScope)

    val afterReadAll =
        appPreferences.articleListOptions.afterReadAllBehavior.stateIn(viewModelScope)

    private val filterStatus = filter
        .map { it.status }
        .distinctUntilChanged()

    private val _counts = filterStatus
        .flatMapLatest { status ->
            account.countAll(status)
        }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val _savedSearchCounts = filterStatus
        .flatMapLatest { status ->
            account.countAllBySavedSearch(status)
        }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    @OptIn(FlowPreview::class)
    private val debouncedSearchQuery = _searchQuery
        .debounce { query -> if (query.isBlank()) 0L else 200L }
        .distinctUntilChanged()

    val articles: Flow<PagingData<Article>> =
        combine(
            filter,
            debouncedSearchQuery,
            articlesSince,
            sortOrder
        ) { filter, query, since, sort ->
            account.buildArticlePager(
                filter = filter,
                query = query,
                sortOrder = sort,
                since = since
            ).flow
        }
            .flatMapLatest { it }
            .cachedIn(viewModelScope)

    private val sharedFeeds = account.feeds
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val allSavedSearches = account.savedSearches
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val allFolders = account.folders
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val folders: Flow<List<Folder>> = combine(
        allFolders,
        _counts,
        filter,
    ) { folders, latestCounts, filter ->
        folders.map { copyFolderCounts(it, latestCounts, filter) }
            .withPositiveCount(filter.status)
    }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val savedSearches: Flow<List<SavedSearch>> = combine(
        allSavedSearches,
        _savedSearchCounts,
        filter,
    ) { searches, latestCounts, filter ->
        searches.map { copySavedSearchCounts(it, latestCounts) }
            .filter { filter.status == ArticleStatus.ALL || it.count > 0 || it.query != null }
    }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val allFeeds = account.taggedFeeds
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val showOnboarding = allFeeds.map { it.isEmpty() }.distinctUntilChanged()

    val topLevelFeeds = combine(
        sharedFeeds,
        _counts,
        filter,
    ) { feeds, latestCounts, filter ->
        feeds.filter { !it.isReadLater }
            .map { copyFeedCounts(it, latestCounts) }
            .withPositiveCount(filter.status)
    }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val readLaterFeed: Flow<Feed?> = combine(
        sharedFeeds,
        _counts,
    ) { feeds, latestCounts ->
        feeds.find { it.isReadLater }
            ?.let { copyFeedCounts(it, latestCounts) }
    }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val currentFeed: Flow<Feed?> = combine(allFeeds, filter) { feeds, filter ->
        if (filter is ArticleFilter.Feeds) {
            feeds.find { it.id == filter.feedID }
        } else {
            null
        }
    }

    private val sidebar: Flow<List<SidebarItem>> = combine(
        readLaterFeed,
        savedSearches,
        folders,
        topLevelFeeds,
        filter,
    ) { readLater, searches, folders, feeds, filter ->
        SidebarItem.buildList(
            status = filter.status,
            readLaterFeed = readLater,
            savedSearches = searches,
            folders = folders,
            feeds = feeds,
        )
    }

    private val _sidebarItem = MutableStateFlow<SidebarItem?>(null)

    private val sidebarListener: Flow<SidebarItem?> =
        listSwipeBottom.flatMapLatest { swipeBottom ->
            if (swipeBottom == ArticleListVerticalSwipe.DISABLED) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                combine(sidebar, filter) { sidebar, filter ->
                    val found = sidebar.find { it.isSelected(filter) }
                    if (found != null) return@combine found

                    val stale = _sidebarItem.value?.takeIf { it.isSelected(filter) }
                        ?: return@combine null

                    SidebarItem(
                        toFilter = stale.toFilter,
                        isSelected = stale.isSelected,
                        next = findFreshItem(stale, sidebar, filter.status),
                    )
                }
            }
        }

    private fun findFreshItem(
        stale: SidebarItem,
        sidebar: List<SidebarItem>,
        status: ArticleStatus,
    ): SidebarItem? {
        var search: SidebarItem? = stale.next

        while (search != null) {
            val searchFilter = search.toFilter(status)
            val match = sidebar.find { it.isSelected(searchFilter) }
            if (match != null) {
                return match
            }
            search = search.next
        }

        return null
    }

    val statusCount: Flow<Long> = filterStatus
        .flatMapLatest { status ->
            val countable = if (status == ArticleStatus.STARRED) ArticleStatus.STARRED else UNREAD
            account.countAllByStatus(countable)
        }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val todayCount: Flow<Long> = _counts.combine(filterStatus) { _, status ->
        val countable = if (status == ArticleStatus.STARRED) ArticleStatus.STARRED else UNREAD
        account.countToday(countable)
    }
        .flowOn(Dispatchers.IO)
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val unreadCount: Flow<Long> = combine(
        filter,
        debouncedSearchQuery,
    ) { filter, query ->
        account.countUnread(filter = filter, query = query)
    }.flatMapLatest {
        it
    }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)


    val showUnauthorizedMessage: Boolean
        get() = _showUnauthorizedMessage == UnauthorizedMessageState.SHOW

    val article: Article?
        get() = _article

    val searchQuery: Flow<String>
        get() = _searchQuery

    val searchState: Flow<SearchState>
        get() = _searchState

    val nextFilter: Flow<SidebarItem?> = _sidebarItem.map { it?.next }

    init {
        viewModelScope.launch {
            sidebarListener.collect {
                _sidebarItem.value = it
            }
        }

        if (syncFlushInterval != null) {
            viewModelScope.launch {
                while (true) {
                    delay(syncFlushInterval)
                    withIOContext { account.sendArticleStatus() }
                }
            }
        }

        refreshAll()
    }

    fun selectArticleFilter(status: ArticleStatus = currentStatus) {
        updateFilter(ArticleFilter.Articles(articleStatus = status))
    }

    fun selectToday() {
        updateFilter(ArticleFilter.Today(todayStatus = currentStatus))
    }

    fun selectStatus(status: ArticleStatus) {
        updateFilter(latestFilter.withStatus(status))
    }

    fun selectFeed(feedID: String, folderTitle: String? = null) {
        updateFilter(
            ArticleFilter.Feeds(
                feedID = feedID,
                folderTitle = folderTitle,
                feedStatus = currentStatus
            )
        )
    }

    fun selectSavedSearch(savedSearchID: String) {
        updateFilter(
            ArticleFilter.SavedSearches(savedSearchID, savedSearchStatus = currentStatus)
        )
    }

    fun selectSavedSearch(savedSearch: SavedSearch) {
        val query = savedSearch.query

        if (!savedSearch.isLocalQuery || query.isNullOrBlank()) {
            clearSearch()
            selectSavedSearch(savedSearch.id)
            return
        }

        updateFilter(ArticleFilter.Articles(articleStatus = currentStatus))
        _searchQuery.value = query
        _searchState.value = SearchState.ACTIVE
        resetScrollHighWaterMark()
    }

    fun selectFolder(title: String) {
        updateFilter(
            ArticleFilter.Folders(folderTitle = title, folderStatus = currentStatus)
        )
    }

    fun markAllRead(
        onArticlesCleared: () -> Unit = {},
        range: MarkRead = MarkRead.All,
        filter: ArticleFilter = latestFilter,
        query: String? = _searchQuery.value,
    ) {
        viewModelScope.launchIO {
            val articleIDs = account.unreadArticleIDs(
                filter = filter,
                range = range,
                sortOrder = sortOrder.value,
                query = query,
            )

            account.markAllRead(articleIDs)

            launchIO {
                notificationHelper.dismissNotifications(articleIDs)
            }

            if (range != MarkRead.All) {
                return@launchIO
            }

            if (afterReadAll.value == AfterReadAllBehavior.OPEN_DRAWER) {
                onArticlesCleared()
            } else if (afterReadAll.value == AfterReadAllBehavior.OPEN_NEXT_FEED) {
                openNextFeedOnAllRead(onArticlesCleared)
            }
        }
    }

    fun summarizeArticlePreviews(articles: List<Article>) {
        if (articles.isEmpty() || aiSummaryPreviewJob?.isActive == true) {
            return
        }

        val articleBatch = articles.distinctBy { it.id }

        articleBatch.forEach { article ->
            if (aiSummaryPreviews[article.id]?.result.isNullOrBlank()) {
                aiSummaryPreviews[article.id] = ArticleAiPreviewState(isLoading = true)
            }
        }

        aiSummaryPreviewJob = viewModelScope.launch(ioDispatcher) {
            articleBatch.forEach { article ->
                val cachedResult = articleAiRepository.cachedResult(
                    action = ArticleAiAction.PREVIEW_SUMMARY,
                    article = article,
                )?.trim()?.takeIf { it.isNotBlank() }
                val result = cachedResult?.let(Result.Companion::success)
                    ?: articleAiRepository.run(
                        action = ArticleAiAction.PREVIEW_SUMMARY,
                        article = article,
                        forceRefresh = true,
                    )

                withUIContext {
                    aiSummaryPreviews[article.id] = result.fold(
                        onSuccess = {
                            ArticleAiPreviewState(
                                result = it.trim(),
                                isCached = cachedResult != null,
                            )
                        },
                        onFailure = {
                            ArticleAiPreviewState(
                                error = it.localizedMessage ?: it.message ?: it.toString(),
                            )
                        },
                    )
                }
            }
        }
    }

    fun loadOfflinePackageStates(articles: List<Article>) {
        if (articles.isEmpty()) {
            return
        }

        viewModelScope.launchIO {
            val records = articleOfflinePackageDownloader.findRecords(articles.map { it.id })

            withUIContext {
                articles.forEach { article ->
                    val record = records[article.id]
                    if (record == null) {
                        offlinePackageRecords.remove(article.id)
                    } else {
                        offlinePackageRecords[article.id] = record
                    }
                }
            }
        }
    }

    fun observeWallabagExportStates(articles: List<Article>) {
        if (articles.isEmpty() || !wallabagArticleExporter.isConfigured()) {
            wallabagExportStateJob?.cancel()
            wallabagExportRecords.clear()
            return
        }

        wallabagExportStateJob?.cancel()
        wallabagExportStateJob = viewModelScope.launch(ioDispatcher) {
            wallabagArticleExporter.observeRecords(articles.map { it.id }).collect { records ->
                withUIContext {
                    articles.forEach { article ->
                        val record = records[article.id]
                        if (record == null) {
                            wallabagExportRecords.remove(article.id)
                        } else {
                            wallabagExportRecords[article.id] = record
                        }
                    }

                    val visibleIDs = articles.mapTo(mutableSetOf()) { it.id }
                    wallabagExportRecords.keys
                        .filter { it !in visibleIDs }
                        .forEach(wallabagExportRecords::remove)
                }
            }
        }
    }

    fun generateArticleDigest(articles: List<Article>) {
        if (articles.isEmpty() || aiDigestState.isLoading) {
            return
        }

        aiDigestState = ArticleAiDigestState(isLoading = true)

        viewModelScope.launchIO {
            val result = articleAiRepository.runDigest(articles)

            withUIContext {
                aiDigestState = result.fold(
                    onSuccess = { ArticleAiDigestState(result = it.trim()) },
                    onFailure = {
                        ArticleAiDigestState(
                            error = it.localizedMessage ?: it.message ?: it.toString(),
                        )
                    },
                )
            }
        }
    }

    fun generateArticleDigest() {
        if (aiDigestState.isLoading) {
            return
        }

        aiDigestState = ArticleAiDigestState(isLoading = true)

        viewModelScope.launchIO {
            val articles = account.findArticles(
                filter = latestFilter,
                query = _searchQuery.value,
                sortOrder = sortOrder.value,
                since = articlesSince.value,
                limit = DIGEST_ARTICLE_LIMIT,
            )
            val result = articleAiRepository.runDigest(articles)

            withUIContext {
                aiDigestState = result.fold(
                    onSuccess = { ArticleAiDigestState(result = it.trim()) },
                    onFailure = {
                        ArticleAiDigestState(
                            error = it.localizedMessage ?: it.message ?: it.toString(),
                        )
                    },
                )
            }
        }
    }

    fun clearArticleDigest() {
        aiDigestState = ArticleAiDigestState()
    }

    fun createMuteFeedRule(article: Article): Boolean {
        val pattern = article.feedURL?.takeIf { it.isNotBlank() }
            ?: article.feedName.takeIf { it.isNotBlank() }
            ?: return false
        val ruleName = article.feedName.takeIf { it.isNotBlank() } ?: pattern

        addAutomationRule(
            ArticleAutomationRule(
                name = "Mute $ruleName",
                field = ArticleRuleField.FEED,
                pattern = pattern,
                actions = setOf(ArticleRuleAction.MUTE),
            )
        )
        return true
    }

    fun createMuteSimilarRule(article: Article): Boolean {
        val pattern = article.title.trim().takeIf { it.isNotBlank() } ?: return false

        addAutomationRule(
            ArticleAutomationRule(
                name = "Mute similar articles",
                field = ArticleRuleField.TITLE,
                pattern = pattern,
                actions = setOf(ArticleRuleAction.MUTE),
            )
        )
        return true
    }

    fun createNotifyAuthorRule(article: Article): Boolean {
        val author = article.author?.trim()?.takeIf { it.isNotBlank() } ?: return false

        addAutomationRule(
            ArticleAutomationRule(
                name = "Notify for $author",
                field = ArticleRuleField.AUTHOR,
                pattern = author,
                actions = setOf(ArticleRuleAction.NOTIFY),
            )
        )
        return true
    }

    fun downloadOfflineAsync(article: Article) {
        viewModelScope.launchIO {
            val offlineOptions = appPreferences.offlineOptions
            val includeFullContent = offlineOptions.includeFullContent.get()
            val includeImages = offlineOptions.includeImages.get()
            val includeAudio = offlineOptions.includeAudio.get()

            articleOfflinePackageDownloader.queue(
                articleID = article.id,
                includeFullContent = includeFullContent,
                includeImages = includeImages,
                includeAudio = includeAudio,
            )
            withUIContext {
                offlinePackageRecords[article.id] = ArticleOfflinePackageRecord(
                    articleID = article.id,
                    state = ArticleOfflinePackageState.QUEUED,
                    includeFullContent = includeFullContent,
                    includeImages = includeImages,
                    includeAudio = includeAudio,
                    bytes = 0,
                    errorMessage = null,
                    updatedAt = 0,
                )
            }
            ArticleOfflinePackageWorker.enqueue(
                context = application.applicationContext,
                wiFiOnly = offlineOptions.downloadOnWiFiOnly.get(),
                requiresCharging = offlineOptions.requireCharging.get(),
            )
        }
    }

    fun removeOfflineAsync(article: Article) {
        viewModelScope.launchIO {
            articleOfflinePackageDownloader.remove(article.id)
            withUIContext {
                offlinePackageRecords.remove(article.id)
            }
        }
    }

    fun retryOfflineAsync(article: Article) {
        val existing = offlinePackageRecords[article.id]

        viewModelScope.launchIO {
            val offlineOptions = appPreferences.offlineOptions
            val includeFullContent =
                existing?.includeFullContent ?: offlineOptions.includeFullContent.get()
            val includeImages = existing?.includeImages ?: offlineOptions.includeImages.get()
            val includeAudio = existing?.includeAudio
                ?: offlineOptions.includeAudio.get()

            articleOfflinePackageDownloader.queue(
                articleID = article.id,
                includeFullContent = includeFullContent,
                includeImages = includeImages,
                includeAudio = includeAudio,
            )
            withUIContext {
                offlinePackageRecords[article.id] = ArticleOfflinePackageRecord(
                    articleID = article.id,
                    state = ArticleOfflinePackageState.QUEUED,
                    includeFullContent = includeFullContent,
                    includeImages = includeImages,
                    includeAudio = includeAudio,
                    bytes = existing?.bytes ?: 0,
                    errorMessage = null,
                    updatedAt = existing?.updatedAt ?: 0,
                )
            }
            ArticleOfflinePackageWorker.enqueue(
                context = application.applicationContext,
                wiFiOnly = offlineOptions.downloadOnWiFiOnly.get(),
                requiresCharging = offlineOptions.requireCharging.get(),
            )
        }
    }

    val isWallabagConfigured: Boolean
        get() = wallabagArticleExporter.isConfigured()

    fun exportToWallabagAsync(article: Article) {
        if (!isWallabagConfigured || article.url == null) {
            return
        }

        viewModelScope.launch(ioDispatcher) {
            val record = wallabagArticleExporter.queue(article.id)
            withUIContext {
                wallabagExportRecords[article.id] = record
            }
            enqueueWallabagExport()
        }
    }

    private fun addAutomationRule(rule: ArticleAutomationRule) {
        account.preferences.automationRules.getAndSet { rules ->
            rules + rule
        }
    }

    val canSaveArticleExternally = account.canSaveArticleExternally.stateIn(viewModelScope)

    fun saveArticleExternallyAsync(articleID: String, onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launchIO {
            val result = account.saveArticleExternally(articleID)
            withUIContext { onComplete(result) }
        }
    }

    fun deletePage(articleID: String) {
        viewModelScope.launchIO {
            account.deletePage(articleID)
            articleImageCacheCleaner.cleanup()
        }
    }

    fun saveForLater(url: String, onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launchIO {
            val result = account.createPage(url)
            withUIContext { onComplete(result) }
        }
    }

    fun removeFeed(
        feedID: String,
        completion: (Result<Unit>) -> Unit = {},
    ) {
        viewModelScope.launchIO {
            val result = account.removeFeed(feedID = feedID)
                .onSuccess {
                    articleImageCacheCleaner.cleanup()
                    resetToDefaultFilter()
                    automaticBackupScheduler?.enqueueAfterChange()
                }
            withUIContext {
                completion(result)
            }
        }
    }

    fun removeFolder(
        folderTitle: String,
        completion: (result: Result<Unit>) -> Unit
    ) {
        viewModelScope.launchIO {
            account.removeFolder(folderTitle).fold(
                onSuccess = {
                    articleImageCacheCleaner.cleanup()
                    resetToDefaultFilter()
                    automaticBackupScheduler?.enqueueAfterChange()
                    completion(Result.success(Unit))
                },
                onFailure = {
                    completion(Result.failure(it))
                }
            )
        }
    }

    private fun refreshFilter(
        filter: ArticleFilter,
        onComplete: () -> Unit,
    ) {
        refreshJob?.cancel()

        refreshJob = viewModelScope.launch(ioDispatcher) {
            if (appPreferences.refreshOnWiFiOnly.get() && !application.isOnWifi()) {
                CapyLog.info("refresh_skipped_mobile", mapOf("type" to "foreground"))
                refreshSkipReason = RefreshSkipReason.Mobile
                onComplete()
                return@launch
            }

            account.refresh(filter)
                .onSuccess {
                    ArticleAiRuleWorker.enqueueIfEligible(
                        context = application,
                        appPreferences = appPreferences,
                        rules = { account.preferences.automationRules.get() },
                    )
                }
                .onFailure { throwable ->
                    if (throwable is UnauthorizedError && _showUnauthorizedMessage == UnauthorizedMessageState.HIDE) {
                        _showUnauthorizedMessage = UnauthorizedMessageState.SHOW
                    }
                }
            FeedIconWorker.enqueue(application, account, appPreferences)
            articleImageCacheCleaner.cleanup()
            articleImagePreloader.enqueue()

            launchIO {
                WidgetUpdater.update(context)
            }

            onComplete()
        }
    }

    fun refresh(filter: ArticleFilter, onComplete: () -> Unit = {}) {
        isPullToRefreshing = true
        updateArticlesSince()

        refreshFilter(filter) {
            updateArticlesSince()
            isPullToRefreshing = false
            resetScrollHighWaterMark()
            onComplete()
        }
    }

    fun refreshAll(onComplete: () -> Unit = {}) {
        if (_refreshAllState.value == AngleRefreshState.RUNNING) {
            return
        }

        _refreshAllState.value = AngleRefreshState.RUNNING
        refreshingAll = true

        refresh(ArticleFilter.default()) {
            _refreshAllState.value = AngleRefreshState.SETTLING
            refreshInitialized = true
            resetScrollHighWaterMark()
            onComplete()

            refreshJob?.invokeOnCompletion {
                refreshingAll = false
            }
        }
    }

    fun updateScrollHighWaterMark(index: Int) {
        if (index > _scrollHighWaterMark) {
            CapyLog.debug(
                "scroll_high_water_mark:update",
                mapOf("previous" to _scrollHighWaterMark, "new" to index)
            )
            _scrollHighWaterMark = index
        }
    }

    fun clampScrollHighWaterMark(itemCount: Int) {
        val lastIndex = itemCount - 1

        if (_scrollHighWaterMark <= lastIndex) {
            return
        }

        CapyLog.debug(
            "scroll_high_water_mark:clamp",
            mapOf("previous" to _scrollHighWaterMark, "new" to lastIndex)
        )

        _scrollHighWaterMark = lastIndex
    }

    fun resetScrollHighWaterMark() {
        CapyLog.debug(
            "scroll_high_water_mark:reset",
            mapOf("previous" to _scrollHighWaterMark)
        )
        _scrollHighWaterMark = -1
    }

    fun markReadOnScroll(articleID: String) {
        if (isPullToRefreshing) {
            CapyLog.debug("mark_read_on_scroll:skip", mapOf("reason" to "pull_to_refresh"))
            return
        }

        if (_refreshAllState.value == AngleRefreshState.RUNNING) {
            CapyLog.debug("mark_read_on_scroll:skip", mapOf("reason" to "refresh_all_running"))
            return
        }

        val range = MarkRead.After(articleID)

        CapyLog.debug(
            "mark_read_on_scroll",
            mapOf(
                "articleID" to articleID,
                "range" to range.toString(),
                "sortOrder" to sortOrder.value.toString(),
                "highWaterMark" to _scrollHighWaterMark,
            )
        )

        viewModelScope.launchIO {
            val articleIDs = account.unreadArticleIDs(
                filter = latestFilter,
                range = range,
                sortOrder = sortOrder.value,
                query = _searchQuery.value,
            )

            CapyLog.debug(
                "mark_read_on_scroll:marking",
                mapOf("count" to articleIDs.size)
            )

            account.markAllRead(articleIDs)

            launchIO {
                notificationHelper.dismissNotifications(articleIDs)
            }
        }
    }

    fun selectArticle(articleID: String, onComplete: (article: Article) -> Unit = {}) {
        if (_article?.id == articleID) {
            return
        }

        val generation = cancelFullContent()
        viewModelScope.launchIO {
            val article = preloadedArticles.remove(articleID) ?: buildArticle(articleID) ?: return@launchIO
            val selected = withUIContext {
                if (generation != fullContentGeneration.get()) {
                    return@withUIContext false
                }
                _article = article
                onComplete(article)
                if (article.fullContent == Article.FullContentState.LOADING) {
                    fullContentJob = viewModelScope.launchIO { fetchFullContent(article, generation) }
                }
                true
            }
            if (!selected) return@launchIO

            launchIO {
                markRead(articleID)
            }
        }
    }

    fun selectArticle(article: Article, onComplete: (article: Article) -> Unit = {}) {
        if (_article?.id == article.id) {
            return
        }

        val generation = cancelFullContent()
        val preloadedArticle = preloadedArticles.remove(article.id)
        val selectedArticle = (preloadedArticle ?: article).copy(read = true)

        _article = selectedArticle
        onComplete(selectedArticle)

        viewModelScope.launchIO {
            launchIO {
                markRead(article.id)
            }

            val hydratedArticle = preloadedArticle ?: buildArticle(article.id)
            withUIContext {
                if (hydratedArticle != null && isCurrentFullContent(article.id, generation)) {
                    _article = hydratedArticle

                    if (hydratedArticle.fullContent == Article.FullContentState.LOADING) {
                        fullContentJob = viewModelScope.launchIO {
                            fetchFullContent(hydratedArticle, generation)
                        }
                    }
                }
            }
        }
    }

    fun preloadAdjacentArticles(articleIDs: List<String?>) {
        val ids = articleIDs
            .filterNotNull()
            .distinct()
            .filterNot { it == _article?.id }

        preloadJob?.cancel()
        if (ids.isEmpty()) {
            return
        }

        preloadJob = viewModelScope.launchIO {
            delay(250)
            val existingKeys = withUIContext {
                val keysToRemove = preloadedArticles.keys.filterNot { it in ids }
                keysToRemove.forEach { preloadedArticles.remove(it) }
                preloadedArticles.keys.toSet()
            }

            ids.forEach { articleID ->
                if (articleID in existingKeys) {
                    return@forEach
                }

                val article = buildArticle(articleID, downloadImages = true) ?: return@forEach
                withUIContext {
                    preloadedArticles[articleID] = article
                }
            }
        }
    }

    fun toggleArticleRead() {
        _article?.let { article ->
            _article = article.copy(read = !article.read)

            viewModelScope.launchIO {
                if (article.read) {
                    markUnread(article.id)
                } else {
                    markRead(article.id)
                }
            }
        }
    }

    fun toggleArticleStar() {
        _article?.let { article ->
            _article = article.copy(starred = !article.starred)

            viewModelScope.launchIO {
                if (article.starred) {
                    removeStar(article.id)
                } else {
                    addStar(article.id)
                }
            }
        }
    }

    fun dismissUnauthorizedMessage() {
        _showUnauthorizedMessage = UnauthorizedMessageState.LATER
    }

    fun clearArticle() {
        cancelFullContent()
        _article = null
    }

    fun startSearch() {
        _searchState.value = SearchState.ACTIVE
    }

    fun clearSearch() {
        if (_searchQuery.value.isNotBlank()) {
            clearArticle()
        }
        _searchQuery.value = ""
        _searchState.value = SearchState.INACTIVE
        resetScrollHighWaterMark()
    }

    fun updateSearch(query: String) {
        clearArticle()
        _searchQuery.value = query
        resetScrollHighWaterMark()
    }

    fun addStarAsync(articleID: String) {
        toggleCurrentStarred(articleID)
        addStar(articleID)
    }

    fun removeStarAsync(articleID: String) = viewModelScope.launchIO {
        toggleCurrentStarred(articleID)
        removeStar(articleID)
    }

    fun markReadAsync(articleID: String) = viewModelScope.launchIO {
        toggleCurrentRead(articleID)
        markRead(articleID)
    }

    fun markSearchResultsReadAsync(onComplete: (Int) -> Unit = {}) {
        viewModelScope.launchIO {
            val articles = currentSearchBatch()
            val articleIDs = articles.map { it.id }
            account.markAllRead(articleIDs)
            notificationHelper.dismissNotifications(articleIDs)
            updateArticlesSince()
            withUIContext { onComplete(articleIDs.size) }
        }
    }

    fun starSearchResultsAsync(onComplete: (Int) -> Unit = {}) {
        viewModelScope.launchIO {
            val articles = currentSearchBatch()
            account.addStars(articles.map { it.id })
            updateArticlesSince()
            withUIContext { onComplete(articles.size) }
        }
    }

    fun saveSearchResultsExternallyAsync(onComplete: (Result<Int>) -> Unit = {}) {
        viewModelScope.launchIO {
            val articles = currentSearchBatch()
            var saved = 0
            var failure: Throwable? = null

            articles.forEach { article ->
                account.saveArticleExternally(article.id).fold(
                    onSuccess = { saved += 1 },
                    onFailure = {
                        if (failure == null) {
                            failure = it
                        }
                    },
                )
            }

            withUIContext {
                if (failure == null) {
                    onComplete(Result.success(saved))
                } else {
                    onComplete(Result.failure(failure))
                }
            }
        }
    }

    fun showAutomationHistory(article: Article) {
        viewModelScope.launchIO {
            val records = articleRuleMatchRecords
                ?.findByArticleID(article.id)
                .orEmpty()

            withUIContext {
                automationHistoryState = AutomationHistoryState(
                    articleTitle = article.title,
                    records = records,
                )
            }
        }
    }

    fun clearAutomationHistory() {
        automationHistoryState = AutomationHistoryState()
    }

    fun saveCurrentSearchAsync(name: String, onComplete: (Result<String>) -> Unit = {}) {
        val query = _searchQuery.value.trim()

        if (query.isBlank()) {
            onComplete(Result.failure(IllegalArgumentException("Search query is empty")))
            return
        }

        viewModelScope.launchIO {
            val result = account.createSavedSearch(name = name.trim(), query = query)

            withUIContext {
                onComplete(result)
            }
        }
    }

    fun markUnreadAsync(articleID: String) = viewModelScope.launchIO {
        toggleCurrentRead(articleID)
        markUnread(articleID)
    }

    fun requestNextFeed() {
        _sidebarItem.value?.next?.let(::selectSidebarItem)
    }

    private fun selectSidebarItem(item: SidebarItem) {
        val filter = item.toFilter(currentStatus)
        updateFilter(filter)
    }

    private fun addStar(articleID: String) {
        viewModelScope.launchIO {
            account.addStar(articleID)
        }
    }

    private suspend fun removeStar(articleID: String) {
        account.removeStar(articleID)
    }

    private suspend fun markRead(articleID: String) {
        account.markRead(articleID)
        notificationHelper.dismissNotifications(listOf(articleID))
    }

    private suspend fun markUnread(articleID: String) {
        account.markUnread(articleID)
    }

    private suspend fun currentSearchBatch(limit: Long = SEARCH_BATCH_LIMIT): List<Article> {
        return account.findArticles(
            filter = latestFilter,
            query = _searchQuery.value,
            sortOrder = sortOrder.value,
            since = articlesSince.value,
            limit = limit,
        )
    }

    private fun resetToDefaultFilter() {
        updateFilter(ArticleFilter.default())
    }

    private fun toggleCurrentStarred(articleID: String) {
        _article?.let { article ->
            if (articleID == article.id) {
                _article = article.copy(starred = !article.starred)
            }
        }
    }

    private fun toggleCurrentRead(articleID: String) {
        _article?.let { article ->
            if (articleID == article.id) {
                _article = article.copy(read = !article.read)
            }
        }
    }

    private fun updateFilter(filter: ArticleFilter) {
        _filter.value = filter
        appPreferences.filter.set(filter)

        clearArticle()
        resetScrollHighWaterMark()

        updateArticlesSince()
    }

    private fun updateArticlesSince() {
        articlesSince.value = OffsetDateTime.now().plusSeconds(1)
    }

    private fun copyFolderCounts(
        folder: Folder,
        counts: Map<String, Long>,
        filter: ArticleFilter
    ): Folder {
        val folderFeeds = folder.feeds.map { copyFeedCounts(it, counts) }

        return folder.copy(
            feeds = folderFeeds.withPositiveCount(filter.status).toMutableList(),
            count = folderFeeds.sumOf { it.count }
        )
    }

    private fun copyFeedCounts(feed: Feed, counts: Map<String, Long>): Feed {
        return feed.copy(count = counts.getOrDefault(feed.id, 0))
    }

    private fun copySavedSearchCounts(
        savedSearch: SavedSearch,
        counts: Map<String, Long>
    ): SavedSearch {
        return savedSearch.copy(count = counts.getOrDefault(savedSearch.id, 0))
    }

    private suspend fun buildArticle(
        articleID: String,
        downloadImages: Boolean = false,
    ): Article? {
        val article = account.findArticle(articleID = articleID) ?: return null
        val cachedFullContent = articleFullContentRecords.find(articleID)
        val hasCachedFullContent = cachedFullContent != null && (article.enableStickyFullContent ||
            articleOfflinePackageDownloader.findRecords(listOf(articleID))[articleID]?.includeFullContent == true)

        val fullContent = if (hasCachedFullContent) {
            Article.FullContentState.LOADED
        } else if (enableStickyFullContent && article.enableStickyFullContent) {
            Article.FullContentState.LOADING
        } else {
            Article.FullContentState.NONE
        }

        val content = when (fullContent) {
            Article.FullContentState.LOADED -> cachedFullContent?.contentHTML.orEmpty()
            Article.FullContentState.LOADING -> ""
            else -> article.defaultContent
        }

        if (fullContent == Article.FullContentState.LOADED) {
            articleImageRecords.replaceArticleRefs(
                articleID = article.id,
                contentHTML = content.ifBlank { article.defaultContent },
                articleURL = article.url?.toString(),
                siteURL = article.siteURL,
            )
        }

        if (downloadImages) {
            articleImageDownloader.downloadPendingForArticle(articleID)
        }

        val cachedImages = cachedImagesForArticle(articleID)

        return article.copy(
            read = true,
            content = content,
            fullContent = fullContent,
            cachedImages = cachedImages,
        )
    }

    private suspend fun cachedImagesForArticle(articleID: String): List<CachedArticleImage> {
        val existingImages = mutableListOf<CachedArticleImage>()
        val missingAssetIDs = mutableListOf<String>()

        articleImageRecords.findCachedImages(articleID).forEach { image ->
            val file = articleImageStore.fileForRelativePath(image.relativePath)
            if (file != null && file.exists() && file.isFile) {
                existingImages.add(image)
            } else {
                missingAssetIDs.add(image.assetID)
            }
        }

        if (existingImages.isNotEmpty() || missingAssetIDs.isNotEmpty()) {
            viewModelScope.launchIO {
                if (existingImages.isNotEmpty()) {
                    articleImageRecords.touchAll(existingImages.map { it.assetID })
                }
                missingAssetIDs.forEach { articleImageRecords.markPending(it, "Cached file missing") }
            }
        }

        return existingImages
    }

    fun fetchFullContentAsync(article: Article? = _article) {
        article ?: return
        if (_article?.id != article.id) return

        val generation = cancelFullContent()
        val stickyFullContentEnabled = enableStickyFullContent
        val loadingArticle = article.copy(
            enableStickyFullContent = article.enableStickyFullContent || stickyFullContentEnabled,
            fullContent = Article.FullContentState.LOADING,
        )
        _article = loadingArticle

        fullContentJob = viewModelScope.launchIO {
            if (stickyFullContentEnabled) {
                if (!account.isFullContentEnabled(feedID = article.feedID)) {
                    account.enableStickyContent(article.feedID)
                }

                withUIContext {
                    clearPreloadedArticlesForFeed(article.feedID)
                }
            }

            fetchFullContent(loadingArticle, generation)
        }
    }

    fun resetFullContent() {
        val article = _article ?: return
        cancelFullContent()
        viewModelScope.launchIO {
            articleImageRecords.replaceArticleRefs(
                articleID = article.id,
                contentHTML = article.defaultContent,
                articleURL = article.url?.toString(),
                siteURL = article.siteURL,
            )
        }

        _article = article.copy(
            content = article.defaultContent,
            enableStickyFullContent = if (enableStickyFullContent) {
                false
            } else {
                article.enableStickyFullContent
            },
            fullContent = Article.FullContentState.NONE
        )

        if (enableStickyFullContent) {
            viewModelScope.launch {
                clearPreloadedArticlesForFeed(article.feedID)
                account.disableStickyContent(article.feedID)
            }
        }
    }

    private fun clearPreloadedArticlesForFeed(feedID: String) {
        preloadedArticles.entries.removeAll { (_, article) ->
            article.feedID == feedID
        }
    }

    private fun cancelFullContent(): Long {
        val generation = fullContentGeneration.incrementAndGet()
        fullContentJob?.cancel()
        fullContentJob = null
        return generation
    }

    private fun isCurrentFullContent(articleID: String, generation: Long): Boolean {
        return generation == fullContentGeneration.get() && _article?.id == articleID
    }

    private suspend fun fetchFullContent(article: Article, generation: Long) {
        val cached = articleFullContentRecords.find(article.id)?.contentHTML?.takeIf { it.isNotBlank() }
        (cached?.let { Result.success(it) } ?: account.fetchFullContent(article))
            .fold(
                onSuccess = { value ->
                    if (isCurrentFullContent(article.id, generation)) {
                        articleFullContentRecords.upsert(
                            articleID = article.id,
                            contentHTML = value,
                        )
                        articleImageRecords.replaceArticleRefs(
                            articleID = article.id,
                            contentHTML = value,
                            articleURL = article.url?.toString(),
                            siteURL = article.siteURL,
                        )
                        articleImageDownloader.downloadPendingForArticle(article.id)
                        val cachedImages = cachedImagesForArticle(article.id)

                        withUIContext {
                            if (isCurrentFullContent(article.id, generation)) {
                                _article = _article?.copy(
                                    content = value,
                                    fullContent = Article.FullContentState.LOADED,
                                    cachedImages = cachedImages,
                                )
                            }
                        }
                    }
                },
                onFailure = {
                    withUIContext {
                        if (!isCurrentFullContent(article.id, generation)) {
                            return@withUIContext
                        }
                        _article = _article?.copy(
                            content = article.defaultContent,
                            fullContent = Article.FullContentState.ERROR
                        )

                        CapyLog.warn(
                            "full_content",
                            mapOf(
                                "error_type" to it::class.simpleName,
                                "error_message" to it.message
                            )
                        )
                        context.showFullContentErrorToast(it)
                    }
                }
            )
    }

    private suspend fun openNextFeedOnAllRead(
        onArticlesCleared: () -> Unit,
    ) {
        val current = _sidebarItem.value
        val next = sidebar.first()

        val nextItem = current?.let { stale ->
            val matched = next.find { it.isSelected(stale.toFilter(latestFilter.status)) }
            matched?.next ?: findFreshItem(stale, next, latestFilter.status)
        }

        if (nextItem != null) {
            selectSidebarItem(nextItem)
        } else {
            if (latestFilter.status == UNREAD) {
                selectArticleFilter()
            }
            onArticlesCleared()
        }
    }

    fun expandFolder(folderName: String, expanded: Boolean) {
        viewModelScope.launchIO {
            account.expandFolder(folderName, expanded = expanded)
        }
    }

    fun updateOpenInBrowser(feedID: String, enabled: Boolean) {
        viewModelScope.launchIO {
            account.updateOpenInBrowser(feedID, enabled = enabled)
            WidgetUpdater.update(context = application.applicationContext)
        }
    }

    fun toggleFeedUnreadBadge(feedID: String, enabled: Boolean) {
        viewModelScope.launchIO {
            account.toggleFeedUnreadBadge(feedID, enabled)
        }
    }

    fun toggleSavedSearchUnreadBadge(id: String, enabled: Boolean) {
        viewModelScope.launchIO {
            account.toggleSavedSearchUnreadBadge(id, enabled)
        }
    }

    fun reloadFavicon(feedID: String) {
        viewModelScope.launchIO {
            account.reloadFavicon(feedID)
        }
    }

    private val latestFilter: ArticleFilter get() = filter.value
    private val currentStatus: ArticleStatus
        get() = latestFilter.status

    private val enableStickyFullContent: Boolean
        get() = appPreferences.enableStickyFullContent.get()
    private val context: Context
        get() = application.applicationContext

    val source = account.source

    fun getArticleLabels(articleID: String?): Flow<List<String>> {
        articleID ?: return emptyFlow()

        return account.getArticleSavedSearches(articleID)
    }

    fun addLabelAsync(articleID: String, savedSearchID: String) {
        viewModelScope.launchIO {
            account.addSavedSearch(articleID, savedSearchID)
        }
    }

    fun removeLabelAsync(articleID: String, savedSearchID: String) {
        viewModelScope.launchIO {
            account.removeSavedSearch(articleID, savedSearchID)
        }
    }

    suspend fun createLabel(articleID: String, name: String): Result<String> {
        return account.createSavedSearch(name).fold(
            onSuccess = { labelID ->
                account.addSavedSearch(articleID, labelID).fold(
                    onSuccess = { Result.success(labelID) },
                    onFailure = { Result.failure(it) }
                )
            },
            onFailure = { Result.failure(it) }
        )
    }

    enum class UnauthorizedMessageState {
        HIDE,
        SHOW,
        LATER,
    }

    companion object {
        val SYNC_FLUSH_INTERVAL = 2.minutes
        private const val DIGEST_ARTICLE_LIMIT = 30L
        private const val SEARCH_BATCH_LIMIT = 200L
    }
}

fun Context.showFullContentErrorToast(throwable: Throwable) {
    val message = when (throwable) {
        is ArticleContent.HttpError if throwable.code == 403 ->
            R.string.full_content_error_forbidden

        is ArticleContent.MissingBodyError -> R.string.full_content_error_missing_response
        else -> R.string.full_content_error_generic
    }

    toast(message)
}

fun countableStatus(filter: ArticleFilter): ArticleStatus {
    return when (filter.status) {
        ArticleStatus.STARRED -> ArticleStatus.STARRED
        else -> UNREAD
    }
}
