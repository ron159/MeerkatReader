package com.capyreader.app.ui.articles.feeds

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.capyreader.app.preferences.AppTheme
import com.capyreader.app.ui.theme.CapyTheme
import com.capyreader.app.ui.theme.LocalAppTheme

@Composable
fun DrawerItem(
    label: @Composable () -> Unit,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: () -> Unit = {},
    icon: (@Composable () -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    shape: Shape = CircleShape,
) {
    val colorScheme = MaterialTheme.colorScheme
    val useMonochromeSelected = selected && LocalAppTheme.current.value == AppTheme.MONOCHROME
    val containerColor = when {
        useMonochromeSelected -> colorScheme.onSurfaceVariant
        selected -> colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    val contentColor = when {
        useMonochromeSelected -> colorScheme.surface
        selected -> colorScheme.onSecondaryContainer
        else -> colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .fillMaxWidth()
            .clip(shape)
            .let { if (containerColor != Color.Transparent) it.background(containerColor) else it }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                role = Role.Tab,
            )
            .padding(start = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(12.dp))
            }
            Box(Modifier.weight(1f)) {
                label()
            }
            if (badge != null) {
                Spacer(Modifier.width(12.dp))
                badge()
            }
        }
    }
}

@Preview
@Composable
fun DrawerItemSelectedPreview() {
    CapyTheme {
        DrawerItem(
            label = { Text("Title Goes Here") },
            selected = true,
            onClick = {},
            onLongClick = {},
        )
    }
}

@Preview
@Composable
fun DrawerItemSelectedMonochromePreview() {
    CapyTheme(AppTheme.MONOCHROME) {
        DrawerItem(
            label = { Text("Title Goes Here") },
            selected = true,
            onClick = {},
            onLongClick = {},
        )
    }
}

@Preview
@Composable
fun DrawerItemPreview() {
    CapyTheme {
        DrawerItem(
            label = { Text("Title Goes Here") },
            selected = false,
            onClick = {},
            onLongClick = {},
        )
    }
}
