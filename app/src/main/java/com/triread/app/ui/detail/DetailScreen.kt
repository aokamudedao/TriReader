package com.triread.app.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.DownloadState
import com.triread.app.domain.model.ShelfBook
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.SourceError
import com.triread.app.ui.components.BookCover
import com.triread.app.ui.reader.SourceCommentSheet
import com.triread.app.domain.model.ReaderTheme
import com.triread.app.ui.theme.readerPalette
import com.triread.app.ui.components.MessageCard
import com.triread.app.ui.components.SourceBadgeFor
import com.triread.app.ui.components.formatDate
import com.triread.app.ui.components.formatWordCount
import com.triread.app.ui.components.openExternal
import java.util.Locale

@Composable
fun DetailScreen(
    key: BookKey,
    onBack: () -> Unit,
    onRead: (BookKey, String) -> Unit,
    onVerifyWenku8: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = (LocalContext.current.applicationContext as TriReaderApp).container
    val viewModel: DetailViewModel = viewModel(
        key = key.canonical,
        factory = DetailViewModel.factory(container, key),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val download by viewModel.download.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmRemove by remember { mutableStateOf(false) }
    var showComments by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                text = "作品详情",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            val sourceUrl = state.detail?.sourceUrl
            if (sourceUrl != null) {
                IconButton(onClick = { openExternal(context, sourceUrl) }) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInBrowser,
                        contentDescription = "打开原站",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val detail = state.detail
        when {
            detail == null && state.error != null -> {
                val error = state.error
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    MessageCard(
                        icon = Icons.Outlined.CloudOff,
                        title = "详情加载失败",
                        message = error?.message ?: "请稍后重试",
                        actionLabel = "重试",
                        onAction = viewModel::refresh,
                        secondaryLabel = if (error is SourceError.NeedsVerification) "去文库8 完成验证" else null,
                        onSecondary = if (error is SourceError.NeedsVerification) onVerifyWenku8 else null,
                    )
                }
            }

            detail == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "正在加载详情…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            else -> DetailContent(
                detail = detail,
                shelf = state.shelf,
                warning = state.warning,
                refreshing = state.refreshing,
                download = download,
                onDownload = viewModel::startDownload,
                onCancelDownload = viewModel::cancelDownload,
                onClearDownload = viewModel::clearDownload,
                onAdd = viewModel::addToShelf,
                onRemoveRequest = { confirmRemove = true },
                onRead = { chapterId ->
                    viewModel.prepareRead()
                    onRead(key, chapterId)
                },
                onOpenComments = { showComments = true },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("移出书架") },
            text = { Text("将本书移出书架？阅读进度会一并清除，已缓存的章节不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = false
                        viewModel.removeFromShelf()
                    },
                ) { Text("移出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("取消") }
            },
        )
    }

    if (showComments && key.source != SourceId.LOCAL) {
        val firstChapterId = state.detail?.chapters?.firstOrNull()?.id.orEmpty()
        SourceCommentSheet(
            bookKey = key,
            chapterId = firstChapterId,
            sourceUrl = state.detail?.sourceUrl,
            palette = readerPalette(ReaderTheme.WARM),
            onDismiss = { showComments = false },
        )
    }
}

private sealed interface ChapterRow {
    data class GroupHeader(val groupIndex: Int, val title: String, val count: Int, val collapsed: Boolean) : ChapterRow
    data class Chapter(val chapter: ChapterRef, val isCurrent: Boolean) : ChapterRow
}

@Composable
private fun DetailContent(
    detail: BookDetail,
    shelf: ShelfBook?,
    warning: String?,
    refreshing: Boolean,
    download: DownloadState?,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onClearDownload: () -> Unit,
    onAdd: () -> Unit,
    onRemoveRequest: () -> Unit,
    onRead: (String) -> Unit,
    onOpenComments: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var descExpanded by rememberSaveable(detail.key.canonical) { mutableStateOf(false) }
    var filterActive by rememberSaveable(detail.key.canonical) { mutableStateOf(false) }
    var filterQuery by rememberSaveable(detail.key.canonical) { mutableStateOf("") }
    val lastReadId = shelf?.lastChapterId
    val collapsed = remember(detail.key.canonical) {
        mutableStateMapOf<Int, Boolean>().apply {
            detail.groups.forEachIndexed { index, group ->
                val containsCurrent = lastReadId != null && group.chapters.any { it.id == lastReadId }
                if (!(index == 0 || containsCurrent)) this[index] = true
            }
        }
    }
    val chapters = detail.chapters
    val startChapterId = lastReadId?.takeIf { id -> chapters.any { it.id == id } } ?: chapters.firstOrNull()?.id

    val rows: List<ChapterRow> = run {
        val query = filterQuery.trim()
        if (filterActive && query.isNotEmpty()) {
            chapters.filter { it.title.contains(query, ignoreCase = true) }
                .map { ChapterRow.Chapter(it, it.id == lastReadId) }
        } else {
            buildList {
                detail.groups.forEachIndexed { groupIndex, group ->
                    val isCollapsed = collapsed[groupIndex] == true
                    if (group.title != null || detail.groups.size > 1) {
                        add(
                            ChapterRow.GroupHeader(
                                groupIndex = groupIndex,
                                title = group.title ?: "正文",
                                count = group.chapters.size,
                                collapsed = isCollapsed,
                            ),
                        )
                    }
                    if (!isCollapsed) {
                        group.chapters.forEach { chapter ->
                            add(ChapterRow.Chapter(chapter, chapter.id == lastReadId))
                        }
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
    ) {
        item(key = "book_header") {
            Row {
                BookCover(
                    title = detail.title,
                    author = detail.author,
                    coverUrl = detail.coverUrl,
                    source = detail.key.source,
                    modifier = Modifier
                        .width(104.dp)
                        .aspectRatio(0.68f),
                    corner = 12.dp,
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = detail.author.ifBlank { "作者未知" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceBadgeFor(detail.key.source)
                    }
                    Spacer(Modifier.height(8.dp))
                    val meta = buildList {
                        add("${detail.chapterCount} 章")
                        formatWordCount(detail.stats.wordCount)?.let(::add)
                        detail.stats.views?.takeIf { it > 0 }?.let { add("${formatNumber(it)} 浏览") }
                        detail.stats.updatedAt?.let(::formatDate)?.let { add("更新 $it") }
                    }
                    Text(
                        text = meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (detail.availableTranslations.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "译文引擎：${detail.availableTranslations.joinToString(" / ") { it.label }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shelf == null) {
                    OutlinedButton(
                        onClick = onAdd,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("加入书架")
                    }
                } else {
                    OutlinedButton(
                        onClick = onRemoveRequest,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("已在书架")
                    }
                }
                Button(
                    onClick = { startChapterId?.let(onRead) },
                    enabled = startChapterId != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = if (shelf?.hasProgress == true) "继续阅读" else "开始阅读",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (warning != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                ) {
                    Text(
                        text = "刷新失败，正在显示缓存内容：$warning",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (detail.key.source != SourceId.LOCAL) {
            item(key = "comments_entry") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenComments() },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "源站评论",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "›",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "download") {
            DownloadCard(
                detail = detail,
                state = download,
                onDownload = onDownload,
                onCancel = onCancelDownload,
                onClear = onClearDownload,
            )
            Spacer(Modifier.height(14.dp))
        }

        if (detail.description.isNotBlank()) {
            item(key = "description") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "简介",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = detail.description.trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (descExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (detail.description.length > 90) {
                            TextButton(
                                onClick = { descExpanded = !descExpanded },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                            ) {
                                Text(if (descExpanded) "收起" else "展开全部")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        if (detail.tags.isNotEmpty()) {
            item(key = "tags") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.tags.take(16).forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = tag,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        item(key = "toc_header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "目录",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = buildString {
                            append("共 ${detail.chapterCount} 章")
                            if (shelf?.lastChapterTitle != null) append(" · 上次读到「${shelf.lastChapterTitle}」")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = {
                    filterActive = !filterActive
                    if (!filterActive) filterQuery = ""
                }) {
                    Icon(
                        imageVector = if (filterActive) Icons.Outlined.Close else Icons.Outlined.Search,
                        contentDescription = if (filterActive) "关闭目录搜索" else "搜索目录",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (filterActive) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicTextField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (filterQuery.isEmpty()) {
                                        Text(
                                            text = "筛选章节标题，如「序章」「第 1 章」",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                    }
                }
            }
            if (chapters.isEmpty()) {
                Text(
                    text = "目录为空",
                    modifier = Modifier.padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(items = rows, key = { row ->
            when (row) {
                is ChapterRow.GroupHeader -> "group_${row.groupIndex}"
                is ChapterRow.Chapter -> "chapter_${row.chapter.id}"
            }
        }) { row ->
            when (row) {
                is ChapterRow.GroupHeader -> GroupHeaderRow(
                    row = row,
                    onToggle = { collapsed[row.groupIndex] = !row.collapsed },
                )

                is ChapterRow.Chapter -> ChapterRowItem(
                    chapter = row.chapter,
                    isCurrent = row.isCurrent,
                    showIndex = filterQuery.isBlank(),
                    onClick = { onRead(row.chapter.id) },
                )
            }
        }

        if (rows.isEmpty()) {
            item(key = "toc_empty") {
                Text(
                    text = "没有匹配「${filterQuery.trim()}」的章节",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun GroupHeaderRow(row: ChapterRow.GroupHeader, onToggle: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp)
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (row.collapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                contentDescription = if (row.collapsed) "展开分卷" else "收起分卷",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${row.count} 章",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChapterRowItem(
    chapter: ChapterRef,
    isCurrent: Boolean,
    showIndex: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 11.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIndex) {
                Text(
                    text = (chapter.index + 1).toString(),
                    modifier = Modifier.width(38.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = chapter.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (isCurrent) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "上次读到",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private fun formatNumber(value: Long): String = when {
    value >= 10_000 -> String.format(Locale.US, "%.1f 万", value / 10_000.0)
    else -> value.toString()
}



@Composable
private fun DownloadCard(
    detail: BookDetail,
    state: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onClear: () -> Unit,
) {
    val chapterCount = detail.chapterCount
    val canStart = state == null && chapterCount > 0
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (canStart) Modifier.clickable(onClick = onDownload) else Modifier),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state?.isComplete == true) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                            tint = if (state?.isComplete == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            state == null -> "缓存本书到本地"
                            state.isRunning -> "正在缓存 ${state.done} / ${state.total} 章"
                            state.isComplete -> "已缓存全部 ${state.total} 章"
                            else -> "已缓存 ${state.done} / ${state.total} 章" + if (state.failed > 0) " · 失败 ${state.failed}" else ""
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            chapterCount <= 0 -> "目录为空，暂时无法缓存"
                            state == null -> "共 $chapterCount 章 · 缓存后离线也能阅读"
                            state.isRunning -> "按书源限速逐章下载，可继续阅读其他内容"
                            state.isComplete -> "离线可读，无需网络"
                            else -> "已下载的章节可离线阅读，可继续缓存剩余章节"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    state == null && chapterCount > 0 -> Text(
                        text = "缓存",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )

                    state?.isRunning == true -> TextButton(onClick = onCancel) { Text("暂停") }
                    state != null -> Row {
                        if (!state.isComplete) {
                            TextButton(onClick = onDownload) { Text("继续") }
                        }
                        TextButton(onClick = onClear) { Text("清除") }
                    }
                }
            }
            if (state != null && state.isRunning) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}
