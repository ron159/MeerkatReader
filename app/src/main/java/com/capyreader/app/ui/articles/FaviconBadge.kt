package com.capyreader.app.ui.articles

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.capyreader.app.R
import com.capyreader.app.preferences.ThemeMode
import com.capyreader.app.ui.theme.CapyTheme
import com.jocmp.capy.logging.CapyLog

private val FaviconShape = RoundedCornerShape(2.dp)

@Composable
fun FaviconBadge(
    url: String?,
    size: Dp = 16.dp
) {
    val placeholder = painterResource(id = R.drawable.favicon_badge_placeholder)

    Box(
        modifier = Modifier
            .clip(FaviconShape)
            .background(Color.White, FaviconShape)
            .padding(1.dp)
    ) {
        if (!url.isNullOrBlank()) {
            val context = LocalContext.current
            val sizePx = with(LocalDensity.current) { size.roundToPx() }
            val request = remember(context, url, sizePx) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(sizePx, sizePx)
                    .precision(Precision.INEXACT)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = "",
                modifier = Modifier.size(size),
                error = placeholder,
                onError = {
                    CapyLog.error("favicon_badge", it.result.throwable)
                }
            )
        } else {
            Image(
                placeholder,
                contentDescription = null,
                modifier = Modifier.size(size),
            )
        }
    }
}

@Preview
@Composable
private fun FaviconBadgePreview() {
    CapyTheme {
        FaviconBadge(url = null)
    }
}


@Preview
@Composable
private fun FaviconBadgePreviewDark() {
    CapyTheme(themeMode = ThemeMode.DARK) {
        FaviconBadge(url = null)
    }
}
