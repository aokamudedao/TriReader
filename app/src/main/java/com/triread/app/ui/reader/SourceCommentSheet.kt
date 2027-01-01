package com.triread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.CommentCapable
import com.triread.app.domain.source.SourceComment
import com.triread.app.domain.source.SourceError
import com.triread.app.ui.components.openExternal
import com.triread.app.ui.theme.ReaderPalette
import kotlinx.coroutines.launch

/** 阅读器内嵌的源站评论区底部面板（ESJ 本章评论 / 绿站作品讨论 / 文库8 书评 / 韩轻评论）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceCommentSheet(
    bookKey: BookKey,
    chapterId: String,
    sourceUrl: String?,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as TriReaderApp
    val source = app.container.sources[bookKey.source]
    val commentSource = source as? CommentCapable
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var items by remember(bookKey.canonical, chapterId) { mutableStateOf<List<SourceComment>>(emptyList()) }
    var page by remember(bookKey.canonical, chapterId) { mutableIntStateOf(0) }
    var hasMore by remember(bookKey.canonical, chapterId) { mutableStateOf(false) }
    var loading by remember(bookKey.canonical, chapterId) { mutableStateOf(true) }
    var error by remember(bookKey.canonical, chapterId) { mutableStateOf<String?>(null) }
    var draft by remember(bookKey.canonical, chapterId) { mutableStateOf("") }
    var replyTo by remember(bookKey.canonical, chapterId) { mutableStateOf<SourceComment?>(null) }
    var sending by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val expandedBodies = remember(bookKey.canonical, chapterId) { mutableMapOf<String, String?>() }
    var bodyVersion by remember { mutableIntStateOf(0) }

    val accent = palette.accent
    val cardBg = palette.surface
    val secondary = palette.secondaryText

    suspend fun load(targetPage: Int, append: Boolean) {
        val cap = commentSource ?: return
        loading = true
        error = null
        runCatching { cap.comments(bookKey, chapterId.takeIf { it.isNotBlank() }, targetPage) }
            .onSuccess { result ->
                items = if (append) (items + result.items).distinctBy { it.id } else result.items
                page = targetPage
                hasMore = result.hasMore
            }
            .onFailure { e ->
                error = e.message ?: "评论加载失败，请稍后重试"
            }
        loading = false
    }

    LaunchedEffect(bookKey.canonical, chapterId) {
        if (commentSource != null) load(0, append = false) else loading = false
    }

    val sourceHint = when (bookKey.source) {
        SourceId.ESJ -> "ESJ · 本章留言"
        SourceId.NOVELIA -> "绿站 · 作品讨论"
        SourceId.WENKU8 -> "文库8 · 书评（点按展开）"
        SourceId.LEGER -> "韩轻 · 源站评论"
        SourceId.LOCAL -> "本地导入文件"
        SourceId.PLUGIN -> "插件 · 源站评论"
    }
    val externalUrl: String? = when (bookKey.source) {
        SourceId.ESJ -> "https://www.esjzone.one/forum/${bookKey.bookId}/$chapterId.html"
        SourceId.NOVELIA -> sourceUrl ?: "https://n.novelia.cc/"
        SourceId.WENKU8 -> "http://www.wenku8.net/wap/article/reviews.php?aid=${bookKey.bookId}&type=all"
        SourceId.LEGER -> "https://novalpie.cc/book/${bookKey.bookId}"
        SourceId.LOCAL, SourceId.PLUGIN -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cardBg,
        contentColor = palette.text,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("源站评论区", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.text)
                    Text(sourceHint, style = MaterialTheme.typography.labelSmall, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { if (!loading && commentSource != null) scope.launch { load(0, append = false) } }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = accent)
                }
                if (externalUrl != null) {
                    IconButton(onClick = { openExternal(context, externalUrl) }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "在原站打开", tint = accent)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = palette.divider)

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    commentSource == null -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("本地导入的书籍没有源站评论区", style = MaterialTheme.typography.bodyMedium, color = secondary)
                        }
                    }
                    loading && items.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = accent)
                        }
                    }
                    error != null && items.isEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = secondary)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { scope.launch { load(0, append = false) } }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = accent)) {
                                Text("重试")
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (items.isEmpty() && error == null) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                        Text("这里还没有讨论，快来发表第一条吧", style = MaterialTheme.typography.bodySmall, color = secondary)
                                    }
                                }
                            }
                            items(items, key = { it.id }) { comment ->
                                CommentItemCard(
                                    comment = comment,
                                    accent = accent,
                                    cardBg = cardBg,
                                    textColor = palette.text,
                                    secondary = secondary,
                                    divider = palette.divider,
                                    onReply = { replyTo = comment },
                                    canReply = commentSource.canPostComments,
                                    onToggleBody = if (comment.reviewId != null) {
                                        {
                                            scope.launch {
                                                bodyVersion++
                                                if (!expandedBodies.containsKey(comment.id)) {
                                                    expandedBodies[comment.id] = null
                                                    bodyVersion++
                                                    val full = runCatching { commentSource.commentBody(bookKey, comment) }.getOrNull()
                                                    expandedBodies[comment.id] = full ?: "（未能加载全文）"
                                                    bodyVersion++
                                                }
                                            }
                                        }
                                    } else null,
                                    expandedBody = expandedBodies[comment.id],
                                )
                            }
                            if (error != null && items.isNotEmpty()) {
                                item {
                                    Text(error.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (page > 0) {
                                        TextButton(
                                            onClick = { scope.launch { load(page - 1, append = false) } },
                                            enabled = !loading,
                                        ) { Text("上一页", color = accent) }
                                        Spacer(Modifier.width(12.dp))
                                    }
                                    if (hasMore) {
                                        OutlinedButton(
                                            onClick = { scope.launch { load(if (items.size >= 20 || bookKey.source == SourceId.ESJ) page + 1 else page + 1, append = false) } },
                                            enabled = !loading,
                                        ) {
                                            if (loading) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = accent)
                                            Spacer(Modifier.width(6.dp))
                                            Text("加载更多 / 下一页", color = accent)
                                        }
                                    }
                                }
                            }
                            item {
                                statusMessage?.let { msg ->
                                    Text(msg, style = MaterialTheme.typography.labelSmall, color = accent)
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.divider)
            if (commentSource != null) {
                if (commentSource.canPostComments) {
                    replyTo?.let { target ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "回复 @${target.author}",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { replyTo = null }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "取消回复", tint = secondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(palette.background, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 3,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
                                cursorBrush = SolidColor(accent),
                                decorationBox = { inner ->
                                    if (draft.isEmpty()) Text("友善交流，分享阅读感想…", style = MaterialTheme.typography.bodyMedium, color = secondary)
                                    inner()
                                },
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = {
                                val text = draft.trim()
                                if (text.isEmpty() || sending) return@Button
                                sending = true
                                statusMessage = null
                                scope.launch {
                                    runCatching {
                                        commentSource.postComment(bookKey, chapterId, text, replyTo?.id?.removePrefix("nv_")?.removePrefix("lg_"))
                                    }.onSuccess {
                                        draft = ""
                                        replyTo = null
                                        statusMessage = "评论已发表"
                                        load(0, append = false)
                                    }.onFailure { e ->
                                        val msg = e.message.orEmpty()
                                        statusMessage = when {
                                            e is SourceError.PermissionDenied || msg.contains("登录") -> "请先前往「我的 → 书源账号」登录后再发表评论"
                                            else -> msg.ifBlank { "发表失败，请稍后重试" }
                                        }
                                    }
                                    sending = false
                                }
                            },
                            enabled = !sending && draft.isNotBlank(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = accent, contentColor = cardBg),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        ) { Text(if (sending) "发送中" else "发表") }
                    }
                } else {
                    Text(
                        "该书源暂不支持应用内发评，可点击右上角「在原站打开」前往源站参与讨论。",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentItemCard(
    comment: SourceComment,
    accent: androidx.compose.ui.graphics.Color,
    cardBg: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    secondary: androidx.compose.ui.graphics.Color,
    divider: androidx.compose.ui.graphics.Color,
    onReply: () -> Unit,
    canReply: Boolean,
    onToggleBody: (() -> Unit)?,
    expandedBody: String?,
) {
    val bodyBg = if (accent == textColor) cardBg else cardBg
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cardBg,
        border = androidx.compose.foundation.BorderStroke(0.6.dp, divider),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(28.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(comment.author.take(1), style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(comment.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (comment.createdAt.isNotBlank() || comment.floor != null) {
                        Text(listOfNotNull(comment.floor, comment.createdAt.takeIf { it.isNotBlank() }).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = secondary)
                    }
                }
                if (canReply) {
                    TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Text("回复", style = MaterialTheme.typography.labelSmall, color = accent)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(comment.content, style = MaterialTheme.typography.bodyMedium, color = textColor)
            if (comment.replies.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().background(secondary.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    comment.replies.take(3).forEach { r ->
                        Text("${r.author}：${r.content}", style = MaterialTheme.typography.bodySmall, color = secondary)
                    }
                }
            }
            if (onToggleBody != null) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onToggleBody, contentPadding = PaddingValues(0.dp)) {
                    Text(
                        text = if (expandedBody == null) "展开全文与 ${comment.replyCount} 条回复" else "收起全文",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
            }
            if (expandedBody != null) {
                Spacer(Modifier.height(4.dp))
                Text(expandedBody, style = MaterialTheme.typography.bodySmall, color = textColor)
            }
        }
    }
}
