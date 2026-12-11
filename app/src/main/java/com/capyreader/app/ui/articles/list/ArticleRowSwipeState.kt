package com.capyreader.app.ui.articles.list

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.capyreader.app.R
import com.capyreader.app.preferences.RowSwipeOption
import com.capyreader.app.ui.LinkOpener
import com.capyreader.app.ui.LocalLinkOpener
import com.capyreader.app.ui.articles.ArticleActions
import com.capyreader.app.ui.articles.LocalArticleActions
import com.capyreader.app.ui.components.ArticleAction
import com.capyreader.app.ui.components.readAction
import com.capyreader.app.ui.components.starAction
import com.jocmp.capy.Article
import me.saket.swipe.SwipeAction

internal data class ArticleRowSwipeState(
    val start: List<SwipeAction>,
    val end: List<SwipeAction>,
) {
    val disabled = start.isEmpty() && end.isEmpty()
}

@Composable
internal fun rememberArticleRowSwipeState(
    article: Article,
    swipeStart: RowSwipeOption,
    swipeEnd: RowSwipeOption,
): ArticleRowSwipeState {
    if (swipeStart == RowSwipeOption.DISABLED && swipeEnd == RowSwipeOption.DISABLED) {
        return EmptySwipeState
    }

    val start = swipeActions(article, swipeStart)
    val end = swipeActions(article, swipeEnd)

    return remember(start, end) {
        ArticleRowSwipeState(
            start = start,
            end = end,
        )
    }
}

private val EmptySwipeState = ArticleRowSwipeState(emptyList(), emptyList())

@Composable
private fun swipeActions(article: Article, option: RowSwipeOption): List<SwipeAction> {
    if (option == RowSwipeOption.DISABLED) {
        return emptyList()
    }

    val actions = LocalArticleActions.current
    val linkOpener = LocalLinkOpener.current
    val backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest

    return remember(article.id, article.read, article.starred, option, actions, linkOpener, backgroundColor) {
        val action = when (option) {
            RowSwipeOption.TOGGLE_STARRED -> starAction(article, actions)
            RowSwipeOption.OPEN_EXTERNALLY -> linkOpener.openLink(article, actions)
            else -> readAction(article, actions)
        }

        listOf(
            SwipeAction(
                onSwipe = action.commit,
                background = backgroundColor,
                icon = {
                    Box(Modifier.padding(16.dp)) {
                        Icon(
                            action.icon,
                            contentDescription = stringResource(action.translationKey)
                        )
                    }
                },
            )
        )
    }
}

private fun LinkOpener.openLink(article: Article, actions: ArticleActions) =
    ArticleAction(
        Icons.AutoMirrored.Rounded.OpenInNew,
        R.string.article_view_open_externally,
    ) {
        val url = article.url ?: return@ArticleAction

        actions.markRead(article.id)

        open(url.toString().toUri())
    }
