package com.capyreader.app.ui.articles.list

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.capyreader.app.preferences.RowSwipeOption
import com.jocmp.capy.Article
import me.saket.swipe.SwipeableActionsBox

@Composable
fun ArticleRowSwipeBox(
    article: Article,
    swipeStart: RowSwipeOption = RowSwipeOption.default,
    swipeEnd: RowSwipeOption = RowSwipeOption.default,
    content: @Composable () -> Unit
) {
    val swipeState = rememberArticleRowSwipeState(
        article = article,
        swipeStart = swipeStart,
        swipeEnd = swipeEnd,
    )

    if (swipeState.disabled) {
        content()
    } else {
        SwipeableActionsBox(
            startActions = swipeState.start,
            endActions = swipeState.end,
            backgroundUntilSwipeThreshold = MaterialTheme.colorScheme.surface
        ) {
            content()
        }
    }
}
