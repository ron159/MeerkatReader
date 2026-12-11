package com.capyreader.app.ui.articles.feeds

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.capyreader.app.R
import com.capyreader.app.common.FeedGroup
import com.capyreader.app.preferences.AppPreferences
import com.capyreader.app.ui.articles.AddFeedButton
import com.capyreader.app.ui.articles.ArticleStatusBar
import com.capyreader.app.ui.articles.ArticleStatusIcon
import com.capyreader.app.ui.articles.CountBadge
import com.capyreader.app.ui.articles.ListHeadline
import com.capyreader.app.ui.articles.ListTitle
import com.capyreader.app.ui.articles.SavedSearchRow
import com.capyreader.app.ui.articles.list.FolderActionMenu
import com.capyreader.app.ui.articles.list.MarkAllReadMenu
import com.capyreader.app.ui.collectChangesWithCurrent
import com.capyreader.app.ui.fixtures.PreviewKoinApplication
import com.capyreader.app.ui.navigationTitle
import com.capyreader.app.ui.savedSearchNavTitle
import com.capyreader.app.ui.theme.CapyTheme
import com.jocmp.capy.ArticleFilter
import com.jocmp.capy.ArticleStatus
import com.jocmp.capy.Feed
import com.jocmp.capy.Folder
import com.jocmp.capy.SavedSearch
import com.jocmp.capy.accounts.Source
import org.koin.compose.koinInject

@Composable
fun FeedList(
    source: Source,
    filter: ArticleFilter,
    statusCount: Long,
    todayCount: Long,
    folders: List<Folder> = emptyList(),
    feeds: List<Feed> = emptyList(),
    readLaterFeed: Feed? = null,
    savedSearches: List<SavedSearch> = emptyList(),
    onFilterSelect: () -> Unit,
    onSelectToday: () -> Unit,
    onSelectStatus: (status: ArticleStatus) -> Unit,
    onSelectSavedSearch: (search: SavedSearch) -> Unit,
    refreshState: AngleRefreshState,
    onRefresh: () -> Unit,
    onSelectFolder: (folder: Folder) -> Unit,
    onSelectFeed: (feed: Feed, folderTitle: String?) -> Unit,
    onMarkAllRead: (filter: ArticleFilter) -> Unit,
    onFeedAdded: (feedID: String) -> Unit,
    onBeforeFeedAdd: () -> Unit = {},
    onNavigateToSettings: () -> Unit,
    showHeader: Boolean = true,
    showArticleShortcuts: Boolean = true,
    showStatusBar: Boolean = true,
    appPreferences: AppPreferences = koinInject(),
) {
    val listState = rememberLazyListState()
    val folderActions = LocalFolderActions.current

    val savedSearchesPref = remember(appPreferences) { appPreferences.pinFeedGroup(FeedGroup.SAVED_SEARCHES) }
    val foldersPref = remember(appPreferences) { appPreferences.pinFeedGroup(FeedGroup.FOLDERS) }
    val feedsPref = remember(appPreferences) { appPreferences.pinFeedGroup(FeedGroup.FEEDS) }
    val savedSearchesExpanded by savedSearchesPref.collectChangesWithCurrent()
    val foldersExpanded by foldersPref.collectChangesWithCurrent()
    val feedsExpanded by feedsPref.collectChangesWithCurrent()

    val folderExpansionOverrides = remember { mutableStateMapOf<String, Boolean>() }

    Column(
        Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
        ) {
            if (showHeader) {
                item(key = "header", contentType = "header") {
                    val buttonState = rememberRefreshButtonState(refreshState)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CapyIcon()
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { onNavigateToSettings() }) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.settings)
                                )
                            }
                            IconButton(onClick = { onRefresh() }) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.feed_nav_drawer_refresh_all),
                                    modifier = Modifier.graphicsLayer {
                                        rotationZ = buttonState.iconRotation
                                    }
                                )
                            }
                            AddFeedButton(
                                iconOnly = true,
                                onComplete = { onFeedAdded(it) },
                                onBeforeAdd = onBeforeFeedAdd,
                            )
                        }
                    }
                }
            }

            if (showArticleShortcuts) {
                item(key = "shortcut_articles", contentType = "shortcut") {
                    Box {
                        val (showArticlesMenu, setShowArticlesMenu) = remember { mutableStateOf(false) }

                        DrawerItem(
                            icon = { ArticleStatusIcon(status = filter.status) },
                            label = {
                                ListTitle(
                                    stringResource(filter.status.navigationTitle),
                                )
                            },
                            badge = { CountBadge(count = statusCount) },
                            selected = filter.hasArticlesSelected(),
                            onClick = { onFilterSelect() },
                            onLongClick = { setShowArticlesMenu(true) },
                        )

                        if (showArticlesMenu) {
                            MarkAllReadMenu(
                                expanded = true,
                                onDismiss = { setShowArticlesMenu(false) },
                                onMarkAllRead = {
                                    onMarkAllRead(ArticleFilter.Articles(articleStatus = filter.status))
                                },
                            )
                        }
                    }
                }

                item(key = "shortcut_today", contentType = "shortcut") {
                    Box {
                        val (showTodayMenu, setShowTodayMenu) = remember { mutableStateOf(false) }

                        DrawerItem(
                            icon = {
                                Icon(
                                    Icons.Rounded.Today,
                                    contentDescription = null
                                )
                            },
                            label = {
                                ListTitle(
                                    stringResource(R.string.filter_today),
                                )
                            },
                            badge = { CountBadge(count = todayCount) },
                            selected = filter.hasTodaySelected(),
                            onClick = { onSelectToday() },
                            onLongClick = { setShowTodayMenu(true) },
                        )

                        if (showTodayMenu) {
                            MarkAllReadMenu(
                                expanded = true,
                                onDismiss = { setShowTodayMenu(false) },
                                onMarkAllRead = {
                                    onMarkAllRead(ArticleFilter.Today(filter.status))
                                },
                            )
                        }
                    }
                }
            }

            if (readLaterFeed != null) {
                item(key = "shortcut_read_later", contentType = "shortcut") {
                    Box {
                        val (showReadLaterMenu, setShowReadLaterMenu) = remember { mutableStateOf(false) }

                        DrawerItem(
                            icon = {
                                Icon(
                                    Icons.Rounded.Bookmark,
                                    contentDescription = null
                                )
                            },
                            label = {
                                ListTitle(
                                    stringResource(R.string.filter_read_later),
                                )
                            },
                            badge = { CountBadge(count = readLaterFeed.count) },
                            selected = filter.isFeedSelected(readLaterFeed),
                            onClick = { onSelectFeed(readLaterFeed, null) },
                            onLongClick = { setShowReadLaterMenu(true) },
                        )

                        if (showReadLaterMenu) {
                            MarkAllReadMenu(
                                expanded = true,
                                onDismiss = { setShowReadLaterMenu(false) },
                                onMarkAllRead = {
                                    onMarkAllRead(
                                        ArticleFilter.Feeds(
                                            feedID = readLaterFeed.id,
                                            folderTitle = null,
                                            feedStatus = filter.status,
                                        )
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item(key = "spacer_top", contentType = "spacer") {
                Spacer(Modifier.height(8.dp))
            }

            if (savedSearches.isNotEmpty()) {
                item(key = "group_saved_searches", contentType = "group_header") {
                    FeedListDivider()
                    FeedGroupHeader(
                        title = stringResource(source.savedSearchNavTitle),
                        expanded = savedSearchesExpanded,
                        onToggle = { savedSearchesPref.set(!savedSearchesExpanded) },
                    )
                }
                if (savedSearchesExpanded) {
                    items(
                        items = savedSearches,
                        key = { "saved_search_${it.id}" },
                        contentType = { "saved_search" },
                    ) { savedSearch ->
                        SavedSearchRow(
                            onSelect = onSelectSavedSearch,
                            selected = filter.isSavedSearchSelected(savedSearch),
                            savedSearch = savedSearch,
                        )
                    }
                }
            }

            if (folders.isNotEmpty()) {
                item(key = "group_folders", contentType = "group_header") {
                    FeedListDivider()
                    FeedGroupHeader(
                        title = stringResource(R.string.nav_headline_folders),
                        expanded = foldersExpanded,
                        onToggle = { foldersPref.set(!foldersExpanded) },
                    )
                }
                if (foldersExpanded) {
                    folders.forEach { folder ->
                        val isExpanded = folderExpansionOverrides[folder.title] ?: folder.expanded
                        item(key = "folder_${folder.title}", contentType = "folder") {
                            val (showMenu, setShowMenu) = remember { mutableStateOf(false) }
                            val showFolderBadge = remember(folder.feeds) {
                                folder.feeds.any { it.showUnreadBadge && it.count > 0 }
                            }
                            Box {
                                DrawerItem(
                                    selected = filter.isFolderSelected(folder),
                                    onClick = { onSelectFolder(folder) },
                                    onLongClick = { setShowMenu(true) },
                                    badge = {
                                        CountBadge(count = folder.count, showBadge = showFolderBadge)
                                    },
                                    icon = {
                                        IconDropdown(
                                            expanded = isExpanded,
                                            onClick = {
                                                val next = !isExpanded
                                                folderExpansionOverrides[folder.title] = next
                                                folderActions.updateExpanded(folder.title, next)
                                            }
                                        )
                                    },
                                    label = {
                                        ListTitle(folder.title)
                                    },
                                )

                                if (showMenu) {
                                    FolderActionMenu(
                                        expanded = true,
                                        folderTitle = folder.title,
                                        onDismissMenuRequest = { setShowMenu(false) },
                                        onRemoveRequest = { title, completion ->
                                            folderActions.removeFolder(title, completion)
                                        },
                                        onMarkAllRead = {
                                            onMarkAllRead(
                                                ArticleFilter.Folders(
                                                    folderTitle = folder.title,
                                                    folderStatus = filter.status,
                                                )
                                            )
                                        },
                                        source = source,
                                    )
                                }
                            }
                        }

                        if (isExpanded) {
                            items(
                                items = folder.feeds,
                                key = { "folder_${folder.title}_feed_${it.id}" },
                                contentType = { "folder_feed" },
                            ) { feed ->
                                Row(Modifier.padding(start = 16.dp)) {
                                    FeedRow(
                                        feed = feed,
                                        onSelect = { onSelectFeed(feed, folder.title) },
                                        onMarkAllRead = {
                                            onMarkAllRead(
                                                ArticleFilter.Feeds(
                                                    feedID = feed.id,
                                                    folderTitle = folder.title,
                                                    feedStatus = filter.status,
                                                )
                                            )
                                        },
                                        selected = filter.isFeedSelected(feed),
                                        source = source,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (feeds.isNotEmpty()) {
                item(key = "group_feeds", contentType = "group_header") {
                    FeedListDivider()
                    FeedGroupHeader(
                        title = stringResource(R.string.nav_headline_feeds),
                        expanded = feedsExpanded,
                        onToggle = { feedsPref.set(!feedsExpanded) },
                    )
                }
                if (feedsExpanded) {
                    items(
                        items = feeds,
                        key = { "feed_${it.id}" },
                        contentType = { "feed" },
                    ) { feed ->
                        FeedRow(
                            feed = feed,
                            onSelect = {
                                onSelectFeed(it, null)
                            },
                            onMarkAllRead = {
                                onMarkAllRead(
                                    ArticleFilter.Feeds(
                                        feedID = feed.id,
                                        folderTitle = null,
                                        feedStatus = filter.status,
                                    )
                                )
                            },
                            selected = filter.isFeedSelected(feed),
                            source = source,
                        )
                    }
                }
            }

            item(key = "spacer_bottom", contentType = "spacer") {
                Spacer(Modifier.height(16.dp))
            }
        }

        if (showStatusBar) {
            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                ArticleStatusBar(
                    status = filter.status,
                    onSelectStatus = onSelectStatus,
                )
            }
        }
    }
}

@Composable
private fun FeedGroupHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Box(
            Modifier
                .weight(1f)
                .clickable(
                    onClick = onToggle,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                )
        ) {
            ListHeadline(text = title)
        }
        IconDropdown(expanded, onClick = onToggle)
        Spacer(Modifier.width(16.dp))
    }
}

@Composable
private fun FeedListDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@Preview
@Composable
fun FeedListPreview() {
    PreviewKoinApplication {
        CapyTheme {
            FeedList(
                source = Source.LOCAL,
                onSelectFolder = {},
                onSelectFeed = { _, _ -> },
                onNavigateToSettings = {},
                onRefresh = {},
                onFilterSelect = {},
                onSelectToday = {},
                onSelectStatus = {},
                filter = ArticleFilter.default(),
                statusCount = 10,
                todayCount = 5,
                onMarkAllRead = {},
                onFeedAdded = {},
                onSelectSavedSearch = {},
                refreshState = AngleRefreshState.STOPPED,
            )
        }
    }
}
