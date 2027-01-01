package com.triread.app.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.DISCOVER_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.ui.components.DiscoverBookRow
import com.triread.app.ui.components.MessageCard
import com.triread.app.ui.components.SourceBadge
import com.triread.app.ui.components.SourceBadgeFor

private val tabOptions: List<Pair<SourceId?, String>> = listOf(
    null to "全部",
    SourceId.ESJ to "ESJ",
    SourceId.WENKU8 to "文库8",
    SourceId.NOVELIA to "绿站",
    SourceId.LEGER to "韩轻",
)

private val esjCategories = listOf("/list/1/" to "轻小说", "/list-21/" to "原创")
private val noveliaSorts = listOf(0 to "更新", 1 to "点击", 2 to "相关")
private val noveliaTypes = listOf(0 to "全部", 1 to "连载", 2 to "完结", 3 to "短篇")

@Composable
fun DiscoverScreen(
    onBookClick: (BookKey) -> Unit,
    onVerifyWenku8: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = (LocalContext.current.applicationContext as TriReaderApp).container
    val viewModel: DiscoverViewModel = viewModel(factory = DiscoverViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var input by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun submit() {
        val text = input.trim()
        if (text.isEmpty()) return
        focusManager.clearFocus()
        keyboard?.hide()
        viewModel.submitSearch(text)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
    ) {
        item(key = "header") {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "发现",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "一次搜索，四个书源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        item(key = "search") {
            SearchBar(
                value = input,
                showClear = state.isSearch && input.isBlank(),
                onValueChange = { input = it },
                onSubmit = ::submit,
                onClear = {
                    input = ""
                    focusManager.clearFocus()
                    viewModel.clearSearch()
                },
            )
            Spacer(Modifier.height(12.dp))
        }

        if (!state.isSearch && state.history.isNotEmpty()) {
            item(key = "history") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "最近",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.history.forEach { keyword ->
                        Surface(
                            onClick = {
                                input = keyword
                                focusManager.clearFocus()
                                viewModel.submitSearch(keyword)
                            },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = keyword,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = "清空",
                        modifier = Modifier
                            .clickable { viewModel.clearHistory() }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        item(key = "tabs") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabOptions.forEach { (source, label) ->
                    FilterChip(
                        selected = state.tab == source,
                        onClick = { viewModel.selectTab(source) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        val currentTab = state.tab
        if (currentTab == null) {
            if (!state.isSearch) {
                item(key = "esj_filter") {
                    EsjCategoryRow(selected = state.esjPath, onSelect = viewModel::setEsjPath)
                    Spacer(Modifier.height(12.dp))
                }
            }
            DISCOVER_SOURCES.forEach { source ->
                allSection(
                    source = source,
                    section = state.section(source),
                    isSearch = state.isSearch,
                    onOpenAll = { viewModel.selectTab(source) },
                    onRetry = { viewModel.retry(source) },
                    onVerify = onVerifyWenku8,
                    onBookClick = onBookClick,
                )
            }
        } else {
            item(key = "filters_$currentTab") {
                when {
                    currentTab == SourceId.NOVELIA -> {
                        if (!state.isSearch) {
                            ChipLine(
                                label = "排序",
                                options = noveliaSorts,
                                selected = state.noveliaSort,
                                onSelect = viewModel::setNoveliaSort,
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        ChipLine(
                            label = "状态",
                            options = noveliaTypes,
                            selected = state.noveliaType,
                            onSelect = viewModel::setNoveliaType,
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    currentTab == SourceId.ESJ && !state.isSearch -> {
                        EsjCategoryRow(selected = state.esjPath, onSelect = viewModel::setEsjPath)
                        Spacer(Modifier.height(12.dp))
                    }

                    currentTab == SourceId.WENKU8 && state.isSearch -> {
                        Text(
                            text = "按书名检索文库8 · 公开章节走 WAP 站点",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
            singleSourceItems(
                source = currentTab,
                section = state.section(currentTab),
                isSearch = state.isSearch,
                onRetry = { viewModel.retry(currentTab) },
                onLoadMore = { viewModel.loadMore(currentTab) },
                onVerify = onVerifyWenku8,
                onBookClick = onBookClick,
            )
        }
    }
}

@Composable
private fun SearchBar(
    value: String,
    showClear: Boolean,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 10.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = "搜索书名、作者或标签",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )
            if (showClear) {
                IconButton(onClick = onClear, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清除搜索",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else if (value.isNotBlank()) {
                TextButton(onClick = onSubmit, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text("搜索", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun EsjCategoryRow(selected: String, onSelect: (String) -> Unit) {
    ChipLine(
        label = "ESJ 分类",
        options = esjCategories,
        selected = selected,
        onSelect = onSelect,
    )
}

@Composable
private fun <T> ChipLine(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        options.forEach { (value, text) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = RoundedCornerShape(50),
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun LazyListScope.allSection(
    source: SourceId,
    section: SourceSectionState,
    isSearch: Boolean,
    onOpenAll: () -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    onBookClick: (BookKey) -> Unit,
) {
    item(key = "all_header_${source.name}") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceBadgeFor(source)
            Spacer(Modifier.width(8.dp))
            Text(
                text = source.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            if (section.loadedOnce) {
                TextButton(
                    onClick = onOpenAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("查看全部", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    when {
        section.loading -> item(key = "all_loading_${source.name}") {
            LoadingRow("正在加载${source.displayName}…")
            Spacer(Modifier.height(14.dp))
        }

        section.notice != null -> item(key = "all_notice_${source.name}") {
            MessageCard(
                icon = Icons.Outlined.Info,
                title = source.displayName,
                message = section.notice,
                compact = true,
            )
            Spacer(Modifier.height(14.dp))
        }

        section.error != null && section.items.isEmpty() -> item(key = "all_error_${source.name}") {
            MessageCard(
                icon = Icons.Outlined.CloudOff,
                title = "${source.displayName} 暂时不可用",
                message = section.error,
                compact = true,
                actionLabel = "重试",
                onAction = onRetry,
                secondaryLabel = if (section.needsVerification) "去验证" else null,
                onSecondary = if (section.needsVerification) onVerify else null,
            )
            Spacer(Modifier.height(14.dp))
        }

        section.items.isEmpty() -> item(key = "all_empty_${source.name}") {
            MessageCard(
                icon = Icons.Outlined.SearchOff,
                title = if (isSearch) "没有找到相关作品" else "暂无内容",
                message = "${source.displayName} 没有返回可显示的结果。",
                compact = true,
            )
            Spacer(Modifier.height(14.dp))
        }

        else -> {
            val shown = section.items.take(DiscoverViewModel.ALL_SECTION_LIMIT)
            itemsIndexed(items = shown, key = { index, book -> "all_${source.name}_${book.key.canonical}_$index" }) { _, book ->
                DiscoverBookRow(
                    book = book,
                    onClick = { onBookClick(book.key) },
                    modifier = Modifier.padding(bottom = 8.dp),
                    showSource = false,
                )
            }
            if (section.items.size > shown.size || section.hasMore) {
                item(key = "all_more_${source.name}") {
                    Text(
                        text = "还有更多，点右上角「查看全部」",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                item(key = "all_gap_${source.name}") { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

private fun LazyListScope.singleSourceItems(
    source: SourceId,
    section: SourceSectionState,
    isSearch: Boolean,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onVerify: () -> Unit,
    onBookClick: (BookKey) -> Unit,
) {
    when {
        section.loading && section.items.isEmpty() -> item(key = "single_loading") {
            LoadingRow("正在加载${source.displayName}…")
        }

        section.notice != null -> item(key = "single_notice") {
            MessageCard(
                icon = Icons.Outlined.Info,
                title = source.displayName,
                message = section.notice,
                compact = true,
            )
        }

        section.error != null && section.items.isEmpty() -> item(key = "single_error") {
            MessageCard(
                icon = Icons.Outlined.CloudOff,
                title = "${source.displayName} 加载失败",
                message = section.error,
                actionLabel = "重试",
                onAction = onRetry,
                secondaryLabel = if (section.needsVerification) "去文库8 完成验证后重试" else null,
                onSecondary = if (section.needsVerification) onVerify else null,
            )
        }

        section.items.isEmpty() && section.loadedOnce -> item(key = "single_empty") {
            MessageCard(
                icon = Icons.Outlined.SearchOff,
                title = if (isSearch) "没有找到相关作品" else "暂无内容",
                message = if (source == SourceId.WENKU8) "试试在顶部输入书名，例如「魔法」。" else "换个关键词或筛选条件再试试。",
            )
        }

        else -> {
            if (section.items.isNotEmpty()) {
                item(key = "single_count") {
                    Text(
                        text = "共 ${section.items.size} 部" + (section.totalPages?.let { " · 共 $it 页" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(items = section.items, key = { index, book -> "single_${source.name}_${book.key.canonical}_$index" }) { _, book ->
                DiscoverBookRow(
                    book = book,
                    onClick = { onBookClick(book.key) },
                    modifier = Modifier.padding(bottom = 8.dp),
                    showSource = false,
                )
            }
            if (section.loadingMore) {
                item(key = "single_more_loading") { LoadingRow("正在加载下一页…") }
            } else if (section.error != null && section.items.isNotEmpty()) {
                item(key = "single_more_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "加载更多失败：${section.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = onLoadMore) { Text("点击重试") }
                    }
                }
            } else if (section.hasMore) {
                item(key = "single_more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(onClick = onLoadMore) { Text("加载更多") }
                    }
                }
            } else if (section.items.isNotEmpty() && section.totalPages != null) {
                item(key = "single_end") {
                    Text(
                        text = "已经到底了",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
