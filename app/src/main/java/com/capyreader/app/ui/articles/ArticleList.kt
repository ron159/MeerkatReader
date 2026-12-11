package com.capyreader.app.ui.articles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.capyreader.app.R
import com.capyreader.app.common.asState
import com.capyreader.app.preferences.AppPreferences
import com.jocmp.capy.Article
import com.jocmp.capy.MarkRead
import com.jocmp.capy.persistence.ArticleIntegrationExportRecord
import com.jocmp.capy.persistence.ArticleOfflinePackageRecord
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import java.time.LocalDateTime

@Composable
fun ArticleList(
    articles: LazyPagingItems<Article>,
    onSelect: (article: Article) -> Unit,
    selectedArticleKey: String?,
    aiSummaryPreviews: Map<String, ArticleAiPreviewState> = emptyMap(),
    offlinePackageRecords: Map<String, ArticleOfflinePackageRecord> = emptyMap(),
    wallabagExportRecords: Map<String, ArticleIntegrationExportRecord> = emptyMap(),
    listState: LazyListState,
    onMarkAllRead: (range: MarkRead) -> Unit = {},
    enableMarkReadOnScroll: Boolean = false,
    dimReadArticles: Boolean = true,
    scrollToTop: () -> Unit = {},
) {
    val articleOptions = rememberArticleOptions().copy(
        dim = dimReadArticles,
    )
    val currentTime = rememberCurrentTime()
    val localDensity = LocalDensity.current
    var listHeight by remember { mutableStateOf(0.dp) }

    StyleProviders(articleOptions) {
        Box(Modifier.fillMaxSize()) {
            key(listState) {
                LazyScrollbar(state = listState) {
                    val listModifier = if (enableMarkReadOnScroll) {
                        Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coordinates ->
                                val nextHeight = with(localDensity) { coordinates.size.height.toDp() }
                                if (nextHeight != listHeight) {
                                    listHeight = nextHeight
                                }
                            }
                    } else {
                        Modifier.fillMaxSize()
                    }
                    LazyColumn(
                        state = listState,
                        modifier = listModifier
                    ) {
                        items(
                            count = articles.itemCount,
                            key = articles.itemKey { it.id },
                            contentType = { index ->
                                val item = articles.peek(index)
                                when {
                                    item == null -> "placeholder"
                                    item.imageURL != null && articleOptions.imagePreview == com.capyreader.app.common.ImagePreview.LARGE -> "large_image"
                                    item.imageURL != null && articleOptions.imagePreview.showInline() -> "inline_image"
                                    else -> "text"
                                }
                            }
                        ) { index ->
                            val item = articles[index]

                            Box(Modifier.animateItem()) {
                                if (item == null) {
                                    PlaceholderArticleRow(
                                        imagePreview = articleOptions.imagePreview,
                                        imagePreviewOnLeft = articleOptions.imagePreviewOnLeft,
                                    )
                                } else {
                                    ArticleRow(
                                        article = item,
                                        index = index,
                                        selected = selectedArticleKey == item.id,
                                        onSelect = {
                                            onSelect(item)
                                        },
                                        onMarkAllRead = onMarkAllRead,
                                        currentTime = currentTime,
                                        options = articleOptions,
                                        aiSummaryPreview = aiSummaryPreviews[item.id],
                                        offlinePackageRecord = offlinePackageRecords[item.id],
                                        wallabagExportRecord = wallabagExportRecords[item.id],
                                    )
                                }
                            }
                        }

                        if (enableMarkReadOnScroll && articles.itemCount > 0) {
                            item(key = "overscroll_box", contentType = "spacer") {
                                FeedOverScrollBox(height = listHeight)
                            }
                        } else {
                            item(key = "bottom_spacer", contentType = "spacer") {
                                Spacer(Modifier.height(120.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FeedOverScrollBox(height: Dp) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
    ) {
        Text(
            stringResource(R.string.end_of_feed_text),
            fontStyle = FontStyle.Italic,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        )
    }
}

@Composable
fun rememberCurrentTime(): LocalDateTime {
    var currentTime by remember { mutableStateOf(LocalDateTime.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = LocalDateTime.now()
            delay(30 * 60 * 1_000)
        }
    }

    return currentTime
}

@Composable
fun rememberArticleOptions(appPreferences: AppPreferences = koinInject()): ArticleRowOptions {
    val showSummary by appPreferences.articleListOptions.showSummary.asState()
    val showIcon by appPreferences.articleListOptions.showFeedIcons.asState()
    val showFeedName by appPreferences.articleListOptions.showFeedName.asState()
    val imagePreview by appPreferences.articleListOptions.imagePreview.asState()
    val imagePreviewOnLeft by appPreferences.articleListOptions.imagePreviewOnLeft.asState()
    val fontScale by appPreferences.articleListOptions.fontScale.asState()
    val shortenTitles by appPreferences.articleListOptions.shortenTitles.asState()
    val accentColors by appPreferences.accentColors.asState()
    val swipeStart by appPreferences.articleListOptions.swipeStart.asState()
    val swipeEnd by appPreferences.articleListOptions.swipeEnd.asState()

    return ArticleRowOptions(
        showSummary = showSummary,
        showIcon = showIcon,
        showFeedName = showFeedName,
        imagePreview = imagePreview,
        imagePreviewOnLeft = imagePreviewOnLeft,
        fontScale = fontScale,
        shortenTitles = shortenTitles,
        accentColors = accentColors,
        swipeStart = swipeStart,
        swipeEnd = swipeEnd,
    )
}
