package com.triread.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.SourceId
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun SourceId.visual(): SourceVisual = when (this) {
    SourceId.ESJ -> SourceVisual.ESJ
    SourceId.WENKU8 -> SourceVisual.WENKU8
    SourceId.NOVELIA -> SourceVisual.NOVELIA
    SourceId.LEGER -> SourceVisual.LEGER
    SourceId.LOCAL -> SourceVisual.LOCAL
    SourceId.PLUGIN -> SourceVisual.PLUGIN
}

@Composable
fun SourceBadgeFor(source: SourceId, modifier: Modifier = Modifier) {
    SourceBadge(source.visual(), modifier)
}

/**
 * Cover with a typographic fallback: source-tinted gradient + title text, overlaid by the
 * remote image when available. If the image fails or is missing, the fallback stays visible.
 */
@Composable
fun BookCover(
    title: String,
    author: String,
    coverUrl: String?,
    source: SourceId,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
    titleSizeSp: Int = 13,
) {
    val visual = source.visual()
    val darkContainer = darken(visual.container, 0.12f)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.verticalGradient(listOf(visual.container, darkContainer)),
            ),
    ) {
        // Typographic fallback sits underneath the real cover.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
        ) {
            Text(
                text = visual.label,
                style = MaterialTheme.typography.labelSmall,
                color = visual.content.copy(alpha = 0.75f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = title,
                color = visual.content,
                fontSize = titleSizeSp.sp,
                lineHeight = (titleSizeSp + 4).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (author.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = author,
                    color = visual.content.copy(alpha = 0.72f),
                    fontSize = (titleSizeSp - 3).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!coverUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val coverPx = LocalPerfConfig.current.coverSizePx
            val request = androidx.compose.runtime.remember(coverUrl, coverPx) {
                ImageRequest.Builder(context)
                    .data(coverUrl)
                    .size(coverPx)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private fun darken(color: Color, amount: Float): Color {
    val f = 1f - amount
    return Color(
        red = color.red * f,
        green = color.green * f,
        blue = color.blue * f,
        alpha = color.alpha,
    )
}

@Composable
fun DiscoverBookRow(
    book: BookSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSource: Boolean = true,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = glassSurfaceColor(0.78f),
        border = glassCardBorder(),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = book.title,
                author = book.author,
                coverUrl = book.coverUrl,
                source = book.key.source,
                modifier = Modifier
                    .width(58.dp)
                    .aspectRatio(0.68f),
                titleSizeSp = 10,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSource) {
                        SourceBadgeFor(book.key.source)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildList {
                        if (book.author.isNotBlank()) add(book.author)
                        book.statusText?.takeIf { it.isNotBlank() }?.let(::add)
                        book.chapterCount?.takeIf { it > 0 }?.let { add("$it 章") }
                    }.joinToString(" · ").ifBlank { "作者未知" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val tags = book.tags.take(3)
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        tags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = tag,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MessageCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = if (compact) 14.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!compact) {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                MaterialThemeButton(text = actionLabel, onClick = onAction)
            }
            if (secondaryLabel != null && onSecondary != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = secondaryLabel,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onSecondary)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun MaterialThemeButton(text: String, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

fun formatWordCount(count: Long?): String? {
    val value = count?.takeIf { it > 0 } ?: return null
    return when {
        value >= 100_000_000 -> String.format(Locale.US, "%.1f 亿字", value / 100_000_000.0)
        value >= 10_000 -> String.format(Locale.US, "%.1f 万字", value / 10_000.0)
        else -> "$value 字"
    }
}

fun formatDate(epochMillis: Long?): String? {
    val value = epochMillis?.takeIf { it > 0 } ?: return null
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(value))
    }.getOrNull()
}

fun isDarkColor(color: Color): Boolean = color.luminance() < 0.5f

fun openExternal(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun ErrorText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}
