package com.capyreader.app.ui.articles

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.capyreader.app.R
import com.capyreader.app.common.ImagePreview
import com.capyreader.app.preferences.AppTheme
import com.capyreader.app.preferences.ThemeMode
import com.capyreader.app.ui.articles.list.ArticleActionMenu
import com.capyreader.app.ui.articles.list.ArticleListItem
import com.capyreader.app.ui.LocalTimeFormats
import com.capyreader.app.ui.articles.list.ArticleRowSwipeBox
import com.capyreader.app.ui.fixtures.ArticleSample
import com.capyreader.app.ui.fixtures.PreviewKoinApplication
import com.capyreader.app.ui.components.LocalSnackbarHost
import com.capyreader.app.ui.theme.CapyTheme
import com.capyreader.app.ui.theme.LocalAppTheme
import com.jocmp.capy.Article
import com.jocmp.capy.EnclosureType
import com.jocmp.capy.ArticleOfflinePackageState
import com.jocmp.capy.MarkRead
import com.jocmp.capy.articles.relativeTime
import com.jocmp.capy.persistence.ArticleIntegrationExportRecord
import com.jocmp.capy.persistence.ArticleOfflinePackageRecord
import java.net.URL
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

data class ArticleRowOptions(
    val showIcon: Boolean = true,
    val showSummary: Boolean = true,
    val showFeedName: Boolean = true,
    val imagePreview: ImagePreview = ImagePreview.default,
    val imagePreviewOnLeft: Boolean = false,
    val fontScale: ArticleListFontScale = ArticleListFontScale.MEDIUM,
    val shortenTitles: Boolean = true,
    val accentColors: Boolean = false,
    val dim: Boolean = true,
    val swipeStart: com.capyreader.app.preferences.RowSwipeOption = com.capyreader.app.preferences.RowSwipeOption.default,
    val swipeEnd: com.capyreader.app.preferences.RowSwipeOption = com.capyreader.app.preferences.RowSwipeOption.default,
)

@Composable
fun ArticleRow(
    article: Article,
    index: Int,
    selected: Boolean,
    onSelect: (articleID: String) -> Unit,
    onMarkAllRead: (range: MarkRead) -> Unit = {},
    currentTime: LocalDateTime,
    options: ArticleRowOptions = ArticleRowOptions(),
    aiSummaryPreview: ArticleAiPreviewState? = null,
    offlinePackageRecord: ArticleOfflinePackageRecord? = null,
    wallabagExportRecord: ArticleIntegrationExportRecord? = null,
) {
    val imageURL = article.imageURL
    val inlineImageOnLeft = imageURL != null &&
        options.imagePreview.showInline() &&
        options.imagePreviewOnLeft
    val isMonochrome = LocalAppTheme.current.value == AppTheme.MONOCHROME
    val dim = article.read && options.dim
    val deEmphasizeFontWeight = dim && isMonochrome
    val colors = listItemColors(
        selected = selected,
        read = dim
    )
    val feedNameColor = findFeedNameColor(
        faviconURL = article.faviconURL,
        accentColors = options.accentColors,
        read = dim,
    )
    val haptics = LocalHapticFeedback.current
    val (isArticleMenuOpen, setArticleMenuOpen) = remember { mutableStateOf(false) }
    val timeFormats = LocalTimeFormats.current
    val relativeTimeText = remember(article.publishedAt, currentTime, timeFormats) {
        relativeTime(
            time = article.publishedAt,
            currentTime = currentTime,
            formats = timeFormats,
        )
    }
    val openArticleMenu = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        setArticleMenuOpen(true)
    }

    ArticleBox(
        onClick = { onSelect(article.id) },
        onLongClick = openArticleMenu,
        article = article,
        swipeStart = options.swipeStart,
        swipeEnd = options.swipeEnd,
    ) {
        ArticleListItem(
            headlineContent = {
                if (article.title.isNotBlank()) {
                    Text(
                        article.title,
                        maxLines = if (options.shortenTitles) 3 else Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (deEmphasizeFontWeight) FontWeight.Light else FontWeight.Bold,
                    )
                }
            },
            overlineContent = {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp)
                ) {

                    if (inlineImageOnLeft && options.showIcon) {
                        FaviconBadge(article.faviconURL)
                        Spacer(Modifier.width(8.dp))
                    }

                    if (options.showFeedName) {
                        Text(
                            text = article.displayFeedName(LocalContext.current),
                            color = feedNameColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (deEmphasizeFontWeight) FontWeight.Light else null,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(16.dp))
                    } else if (inlineImageOnLeft && options.showIcon) {
                        Spacer(Modifier.weight(1f))
                    }
                    ArticleRowStatusMetadata(
                        starred = article.starred,
                        hasAudio = article.enclosureType == EnclosureType.AUDIO,
                        offlineState = offlinePackageRecord?.state,
                        relativeTimeText = relativeTimeText,
                        tint = feedNameColor,
                        fontScale = options.fontScale,
                    )
                }
            },
            supportingContent = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    if (aiSummaryPreview != null) {
                        ArticleAiSummaryPreview(
                            state = aiSummaryPreview,
                            deEmphasizeFontWeight = deEmphasizeFontWeight,
                        )
                    } else if (article.summary.isNotBlank() && options.showSummary) {
                        Text(
                            text = article.summary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (deEmphasizeFontWeight) FontWeight.Light else null,
                        )
                    }
                    if (imageURL != null && options.imagePreview == ImagePreview.LARGE) {
                        ArticleImage(imageURL = imageURL, imagePreview = options.imagePreview)
                    }
                }
            },
            leadingContent = when {
                inlineImageOnLeft -> {
                    {
                        ArticleImage(
                            imageURL = imageURL,
                            imagePreview = options.imagePreview,
                        )
                    }
                }
                options.showIcon -> {
                    { FaviconBadge(article.faviconURL) }
                }
                else -> null
            },
            leadingContentSize = if (inlineImageOnLeft) {
                options.imagePreview.inlineImageSize()
            } else {
                16.dp
            },

            trailingContent = if (
                imageURL != null &&
                options.imagePreview.showInline() &&
                !inlineImageOnLeft
            ) {
                {
                    ArticleImage(
                        imageURL = imageURL,
                        imagePreview = options.imagePreview
                    )
                }
            } else {
                null
            },
            colors = colors
        )

        if (isArticleMenuOpen) {
            val labelsActions = LocalLabelsActions.current
            val snackbarHost = LocalSnackbarHost.current
            val scope = rememberCoroutineScope()
            val articleActions = LocalArticleActions.current
            val savedForLaterMessage = stringResource(R.string.saved_for_later_success)
            val ruleCreatedMessage = stringResource(R.string.article_actions_rule_created)
            val offlineQueuedMessage = stringResource(R.string.article_actions_offline_queued)
            val offlineRemovedMessage = stringResource(R.string.article_actions_offline_removed)
            val wallabagQueuedMessage = stringResource(R.string.article_actions_wallabag_queued)

            ArticleActionMenu(
                expanded = true,
                article = article,
                index = index,
                showLabels = labelsActions.showLabels,
                showSaveForLater = articleActions.showSaveForLater,
                onMarkAllRead = {
                    setArticleMenuOpen(false)
                    onMarkAllRead(it)
                },
                onOpenLabels = {
                    setArticleMenuOpen(false)
                    labelsActions.openSheet(article.id)
                },
                onSaveForLater = { url ->
                    setArticleMenuOpen(false)
                    articleActions.saveForLater(url) { result ->
                        if (result.isSuccess) {
                            scope.launch { snackbarHost.showSnackbar(savedForLaterMessage) }
                        }
                    }
                },
                onMuteFeed = {
                    if (articleActions.muteFeed(article)) {
                        scope.launch { snackbarHost.showSnackbar(ruleCreatedMessage) }
                    }
                },
                onMuteSimilar = {
                    if (articleActions.muteSimilar(article)) {
                        scope.launch { snackbarHost.showSnackbar(ruleCreatedMessage) }
                    }
                },
                onNotifyAuthor = {
                    if (articleActions.notifyAuthor(article)) {
                        scope.launch { snackbarHost.showSnackbar(ruleCreatedMessage) }
                    }
                },
                onShowAutomationHistory = {
                    setArticleMenuOpen(false)
                    articleActions.showAutomationHistory(article)
                },
                onDownloadOffline = {
                    articleActions.downloadOffline(article)
                    scope.launch { snackbarHost.showSnackbar(offlineQueuedMessage) }
                },
                onRetryOffline = {
                    articleActions.retryOffline(article)
                    scope.launch { snackbarHost.showSnackbar(offlineQueuedMessage) }
                },
                onRemoveOffline = {
                    articleActions.removeOffline(article)
                    scope.launch { snackbarHost.showSnackbar(offlineRemovedMessage) }
                },
                offlinePackageRecord = offlinePackageRecord,
                showWallabag = articleActions.showWallabag,
                wallabagExportRecord = wallabagExportRecord,
                onExportWallabag = {
                    articleActions.exportToWallabag(article)
                    scope.launch { snackbarHost.showSnackbar(wallabagQueuedMessage) }
                },
                onDismissRequest = {
                    setArticleMenuOpen(false)
                }
            )
        }
    }
}

internal data class OfflineStatusVisual(
    val icon: ImageVector,
    @param:StringRes val descriptionRes: Int,
    val announcesChanges: Boolean,
)

internal fun offlineStatusVisual(state: ArticleOfflinePackageState): OfflineStatusVisual {
    return when (state) {
        ArticleOfflinePackageState.READY -> OfflineStatusVisual(
            icon = Icons.Rounded.DownloadDone,
            descriptionRes = R.string.article_offline_status_ready,
            announcesChanges = true,
        )
        ArticleOfflinePackageState.FAILED -> OfflineStatusVisual(
            icon = Icons.Rounded.ErrorOutline,
            descriptionRes = R.string.article_offline_status_failed,
            announcesChanges = true,
        )
        ArticleOfflinePackageState.QUEUED -> OfflineStatusVisual(
            icon = Icons.Rounded.Download,
            descriptionRes = R.string.article_offline_status_queued,
            announcesChanges = true,
        )
        ArticleOfflinePackageState.DOWNLOADING -> OfflineStatusVisual(
            icon = Icons.Rounded.Download,
            descriptionRes = R.string.article_offline_status_downloading,
            announcesChanges = true,
        )
        ArticleOfflinePackageState.STALE -> OfflineStatusVisual(
            icon = Icons.Rounded.Download,
            descriptionRes = R.string.article_offline_status_stale,
            announcesChanges = true,
        )
        ArticleOfflinePackageState.NOT_DOWNLOADED -> OfflineStatusVisual(
            icon = Icons.Rounded.Download,
            descriptionRes = R.string.article_offline_status_not_downloaded,
            announcesChanges = false,
        )
    }
}

@Composable
internal fun ArticleRowStatusMetadata(
    starred: Boolean,
    hasAudio: Boolean,
    offlineState: ArticleOfflinePackageState?,
    relativeTimeText: String,
    tint: Color,
    fontScale: ArticleListFontScale,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        if (starred) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.width(12.dp.relative(fontScale)),
            )
        }
        if (hasAudio) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .width(16.dp.relative(fontScale))
                    .padding(end = 2.dp),
            )
        }
        if (offlineState != null) {
            OfflineStatusIcon(
                state = offlineState,
                tint = tint,
                fontScale = fontScale,
            )
        }
        Text(
            text = relativeTimeText,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun OfflineStatusIcon(
    state: ArticleOfflinePackageState,
    tint: Color,
    fontScale: ArticleListFontScale,
    modifier: Modifier = Modifier,
) {
    val visual = offlineStatusVisual(state)
    val description = stringResource(visual.descriptionRes)

    Icon(
        visual.icon,
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .width(14.dp.relative(fontScale))
            .padding(end = 2.dp)
            .clearAndSetSemantics {
                contentDescription = description
                if (visual.announcesChanges) {
                    liveRegion = LiveRegionMode.Polite
                }
            },
    )
}

@Composable
internal fun ArticleAiSummaryPreview(
    state: ArticleAiPreviewState,
    deEmphasizeFontWeight: Boolean,
) {
    val isError = state.error != null
    val text = when {
        state.isLoading -> stringResource(R.string.article_ai_preview_loading)
        isError -> stringResource(R.string.article_ai_preview_error)
        else -> state.result.orEmpty()
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    if (text.isBlank()) {
        return
    }

    val tint = if (isError) colorScheme.error else colorScheme.primary
    val label = stringResource(R.string.article_ai_label_preview_summary)
    val status = when {
        state.isLoading -> null
        isError -> null
        state.isCached -> stringResource(R.string.article_ai_preview_cached)
        else -> stringResource(R.string.article_ai_preview_ready)
    }
    val description = buildList {
        add(label)
        status?.let(::add)
        add(text)
    }.joinToString(". ")

    Surface(
        color = colorScheme.surfaceContainer,
        contentColor = if (isError) colorScheme.error else colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = description
                if (state.isLoading || isError) {
                    liveRegion = LiveRegionMode.Polite
                }
            },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (deEmphasizeFontWeight) FontWeight.Light else null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ArticleImage(
    imageURL: String,
    imagePreview: ImagePreview
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizeModifier = when (imagePreview) {
        ImagePreview.SMALL -> Modifier.size(SMALL_IMAGE_SIZE)
        ImagePreview.MEDIUM -> Modifier.size(MEDIUM_IMAGE_SIZE)
        else -> Modifier
            .fillMaxWidth()
            .aspectRatio(3 / 2f)
    }

    val model: Any = when (imagePreview) {
        ImagePreview.SMALL, ImagePreview.MEDIUM -> {
            val sizePx = with(density) { imagePreview.inlineImageSize().roundToPx() }
            remember(context, imageURL, sizePx) {
                coil3.request.ImageRequest.Builder(context)
                    .data(imageURL)
                    .size(sizePx, sizePx)
                    .precision(coil3.size.Precision.INEXACT)
                    .build()
            }
        }
        else -> imageURL
    }

    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = sizeModifier
            .testTag(ARTICLE_ROW_IMAGE_TAG)
            .clip(MaterialTheme.shapes.small)
            .background(colorScheme.surfaceContainer)
    )
}

@Composable
fun PlaceholderArticleRow(
    imagePreview: ImagePreview = ImagePreview.NONE,
    imagePreviewOnLeft: Boolean = false,
) {
    val inlineImageOnLeft = imagePreviewOnLeft && imagePreview.showInline()

    ListItem(
        leadingContent = {
            Box(
                Modifier
                    .size(
                        if (inlineImageOnLeft) imagePreview.inlineImageSize() else 16.dp
                    )
                    .clip(RoundedCornerShape(2.dp))
                    .background(colorScheme.surfaceContainer)
            )
        },
        overlineContent = {
            Box(
                Modifier
                    .fillMaxWidth(0.4f)
                    .height(12.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(colorScheme.surfaceContainer)
            )
        },
        headlineContent = {
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth(0.75f)
                    .height(14.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(colorScheme.surfaceContainer)
            )
        },
        supportingContent = {
            if (imagePreview == ImagePreview.LARGE) {
                Surface(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(3 / 2f)
                        .clip(MaterialTheme.shapes.small)
                        .background(colorScheme.surfaceContainer)
                ) {}
            }
        },
        trailingContent = {
            if (imagePreview.showInline() && !inlineImageOnLeft) {
                Box(
                    Modifier
                        .size(imagePreview.inlineImageSize())
                        .clip(MaterialTheme.shapes.small)
                        .background(colorScheme.surfaceContainer)
                )
            }
        },
    )
}

@Composable
@Stable
private fun listItemColors(
    selected: Boolean,
    read: Boolean,
): ListItemColors {
    val defaults = ListItemDefaults.colors()
    val isMonochrome = LocalAppTheme.current.value == AppTheme.MONOCHROME
    val dimColors = read && !isMonochrome

    return ListItemDefaults.colors(
        containerColor = if (selected) colorScheme.surfaceVariant else defaults.containerColor,
        headlineColor = if (dimColors) defaults.disabledContentColor else defaults.contentColor,
        supportingColor = if (dimColors) defaults.disabledContentColor else defaults.supportingContentColor
    )
}

@Composable
fun findFeedNameColor(
    faviconURL: String? = null,
    accentColors: Boolean = false,
    read: Boolean,
): Color {
    val appThemeState = LocalAppTheme.current
    val showAccentColor = appThemeState.value.supportsFeedAccentColor && accentColors

    if (showAccentColor) {
        val accentColor = rememberAccentColor(faviconURL)

        if (accentColor != null) {
            return if (read) accentColor.copy(alpha = 0.5f) else accentColor
        }
    }

    val defaults = ListItemDefaults.colors()
    val isMonochrome = appThemeState.value == AppTheme.MONOCHROME

    return if (read && !isMonochrome) {
        defaults.disabledContentColor
    } else {
        defaults.overlineContentColor
    }
}

@Composable
fun StyleProviders(options: ArticleRowOptions, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextStyle provides LocalTextStyle.current.copy(textDirection = TextDirection.Content),
        LocalDensity provides Density(
            LocalDensity.current.density,
            options.fontScale.withLocaleDensity()
        )
    ) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArticleBox(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    article: Article,
    swipeStart: com.capyreader.app.preferences.RowSwipeOption,
    swipeEnd: com.capyreader.app.preferences.RowSwipeOption,
    content: @Composable () -> Unit
) {
    ArticleRowSwipeBox(
        article = article,
        swipeStart = swipeStart,
        swipeEnd = swipeEnd,
    ) {
        Box(
            Modifier
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = stringResource(R.string.article_actions_open_menu)
                ),
        ) {
            content()
        }
    }
}

private val WHITESPACE_REGEX = Regex("\\s+")
private val SMALL_IMAGE_SIZE = 56.dp
private val MEDIUM_IMAGE_SIZE = 84.dp
internal const val ARTICLE_ROW_IMAGE_TAG = "article-row-image"

private fun ImagePreview.inlineImageSize(): Dp = when (this) {
    ImagePreview.MEDIUM -> MEDIUM_IMAGE_SIZE
    else -> SMALL_IMAGE_SIZE
}

@Preview(
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun ArticleRowPreview_Selected_DarkMode() {
    val article = Article(
        id = "288",
        feedID = "123",
        title = "How to use the Galaxy S24's AI photo editing tool",
        author = "Andrew Romero",
        contentHTML = "<div>Test</div>",
        imageURL = "https://example.com",
        summary = "The Galaxy S24 series, while bringing little physical change, packs a lot of AI narrative. One of the biggest Galaxy S24 features is the AI Generative Edit",
        url = URL("https://9to5google.com/?p=605559"),
        updatedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        publishedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        read = true,
        starred = false,
        enclosureType = EnclosureType.AUDIO,
        feedName = "9to5Google - Google news, Pixel, Android, Home, Chrome OS, more"
    )

    PreviewKoinApplication {
        CapyTheme {
            Column {
                ArticleRow(
                    article = article,
                    index = 0,
                    selected = true,
                    onSelect = {},
                    currentTime = LocalDateTime.now(),
                )
                ArticleRow(
                    article = article.copy(read = false),
                    index = 0,
                    selected = false,
                    onSelect = {},
                    currentTime = LocalDateTime.now(),
                )
            }
        }
    }
}

@Preview
@Composable
fun ArticleRowPreview_Selected(@PreviewParameter(ArticleSample::class) article: Article) {
    PreviewKoinApplication {
        CapyTheme {
            ArticleRow(
                article = article,
                index = 0,
                selected = true,
                onSelect = {},
                currentTime = LocalDateTime.now(),
            )
        }
    }
}

@Preview
@Composable
fun ArticleRowPreview_Large(@PreviewParameter(ArticleSample::class) article: Article) {
    PreviewKoinApplication {
        CapyTheme {
            ArticleRow(
                article = article.copy(imageURL = "http://example.com"),
                index = 0,
                selected = true,
                onSelect = {},
                currentTime = LocalDateTime.now(),
                options = ArticleRowOptions(
                    imagePreview = ImagePreview.LARGE
                )
            )
        }
    }
}


@Preview
@Composable
fun ArticleRowPreview_Medium(@PreviewParameter(ArticleSample::class) article: Article) {
    PreviewKoinApplication {
        CapyTheme {
            ArticleRow(
                article = article.copy(
                    imageURL = "http://example.com",
                    starred = true,
                    enclosureType = EnclosureType.AUDIO
                ),
                index = 0,
                selected = true,
                onSelect = {},
                currentTime = LocalDateTime.now(),
                options = ArticleRowOptions(
                    imagePreview = ImagePreview.MEDIUM,
                )
            )
        }
    }
}

@Preview
@Composable
fun ArticleRowPreview_LargeText(@PreviewParameter(ArticleSample::class) article: Article) {
    PreviewKoinApplication {
        CapyTheme {
            ArticleRow(
                article = article.copy(imageURL = "http://example.com"),
                index = 0,
                selected = true,
                onSelect = {},
                currentTime = LocalDateTime.now(),
                options = ArticleRowOptions(
                    imagePreview = ImagePreview.LARGE,
                    fontScale = ArticleListFontScale.MEDIUM
                ),
            )
        }
    }
}

@Preview
@Composable
fun ArticleRowPreview_Unread() {
    val article = Article(
        id = "288",
        feedID = "123",
        title = "How to use the Galaxy S24's AI photo editing tool",
        author = "Andrew Romero",
        contentHTML = "<div>Test</div>",
        imageURL = "http://example.com",
        summary = "Test article here",
        url = URL("https://9to5google.com/?p=605559"),
        updatedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        publishedAt = ZonedDateTime.of(LocalDateTime.now().minusHours(1), ZoneOffset.UTC),
        read = false,
        starred = false,
        feedName = "9to5Google"
    )

    Column {
        ArticleRow(
            article = article,
            index = 0,
            selected = false,
            onSelect = {},
            currentTime = LocalDateTime.now(),
        )
        ArticleRow(
            article = article.copy(imageURL = null),
            index = 0,
            selected = false,
            onSelect = {},
            currentTime = LocalDateTime.now(),
        )
        ArticleRow(
            article = article,
            index = 0,
            selected = false,
            onSelect = {},
            currentTime = LocalDateTime.now(),
            options = ArticleRowOptions(showFeedName = false)
        )
        ArticleRow(
            article = article,
            index = 0,
            selected = false,
            onSelect = {},
            currentTime = LocalDateTime.now(),
            options = ArticleRowOptions(showFeedName = false, imagePreview = ImagePreview.NONE)
        )
        ArticleRow(
            article = article,
            index = 0,
            selected = false,
            onSelect = {},
            currentTime = LocalDateTime.now(),
            options = ArticleRowOptions(
                showFeedName = false,
                showIcon = false,
                imagePreview = ImagePreview.NONE
            )
        )
    }
}

private fun Dp.relative(scale: ArticleListFontScale): Dp {
    return this * scale.relative
}

@Preview(locale = "ar")
@Composable
fun ArticleRowPreview_Rtl() {
    val article = Article(
        id = "288",
        feedID = "123",
        title = "شکایت یِلپ (Yelp) از گوگل: نبردی بر سر نتایج جستجوی محلی",
        author = "Andrew Romero",
        contentHTML = "",
        imageURL = "http://example.com",
        summary = "یِلپ (Yelp) اخیراً از گوگل شکایت کرده و مدعی شده که این غول فناوری از تسلط خود بر جستجوی عمومی به نفع خود در خدمات جستجوی محلی سوءاستفاده میکند. این پرونده در دادگاه فدرال سان200Cفرانسیسکو ثبت شده و هدف از آن دریافت غرامت مالی و صدور حکمی برای جلوگیری از آنچه یِلپ به عنوان اقداما",
        url = URL("https://www.1pezeshk.com/feed"),
        updatedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        publishedAt = ZonedDateTime.of(LocalDateTime.now().minusHours(1), ZoneOffset.UTC),
        read = false,
        starred = false,
        feedName = "یک پزشک"
    )

    ArticleRow(
        article = article,
        index = 0,
        selected = false,
        onSelect = {},
        currentTime = LocalDateTime.now(),
    )
}

@Preview
@Composable
fun ArticleRowPreviewPlaceholder() {
    CapyTheme {
        PlaceholderArticleRow(ImagePreview.LARGE)
    }
}

@Preview(
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun ArticleRowPreview_AccentBar() {
    val article = Article(
        id = "288",
        feedID = "123",
        title = "How to use the Galaxy S24's AI photo editing tool",
        author = "Andrew Romero",
        contentHTML = "<div>Test</div>",
        imageURL = "https://example.com",
        summary = "The Galaxy S24 series packs a lot of AI narrative.",
        url = URL("https://9to5google.com/?p=605559"),
        updatedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        publishedAt = ZonedDateTime.of(2024, 2, 11, 8, 33, 0, 0, ZoneOffset.UTC),
        read = false,
        starred = false,
        feedName = "9to5Google"
    )

    PreviewKoinApplication {
        CapyTheme(
            appTheme = AppTheme.MONOCHROME,
            themeMode = ThemeMode.DARK,
            pureBlack = true,
        ) {
            Column {
                ArticleRow(
                    article = article,
                    index = 0,
                    selected = false,
                    onSelect = {},
                    currentTime = LocalDateTime.now(),
                )
                ArticleRow(
                    article = article.copy(read = true),
                    index = 1,
                    selected = false,
                    onSelect = {},
                    currentTime = LocalDateTime.now(),
                )
            }
        }
    }
}
