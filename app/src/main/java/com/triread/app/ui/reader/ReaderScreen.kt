package com.triread.app.ui.reader

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import com.triread.app.TriReaderApp
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.Bookmark
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.PageMode
import com.triread.app.domain.model.PageTurnAnimation
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.model.TranslationEngine
import com.triread.app.ui.components.openExternal
import com.triread.app.ui.theme.ReaderPalette
import com.triread.app.ui.theme.readerPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private sealed interface TocRow {
    data class Header(val groupIndex: Int, val title: String, val count: Int) : TocRow
    data class Item(val chapter: ChapterRef) : TocRow
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    key: BookKey,
    chapterId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = (LocalContext.current.applicationContext as TriReaderApp).container
    val viewModel: ReaderViewModel = viewModel(
        key = "${key.canonical}#$chapterId",
        factory = ReaderViewModel.factory(container, key, chapterId),
    )
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val palette = remember(settings.theme) { readerPalette(settings.theme) }
    val context = LocalContext.current

    var barsVisible by rememberSaveable { mutableStateOf(true) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showCommentsSheet by rememberSaveable { mutableStateOf(false) }
    var showTocSheet by rememberSaveable { mutableStateOf(false) }
    var showBookmarksSheet by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var lightboxUrl by remember { mutableStateOf<String?>(null) }
    val displayFraction = remember { mutableFloatStateOf(0f) }

    val view = LocalView.current
    val activity = view.context as? Activity
    val systemDark = isSystemInDarkTheme()
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !palette.isDark
                isAppearanceLightNavigationBars = !palette.isDark
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !systemDark
                    isAppearanceLightNavigationBars = !systemDark
                }
            }
            viewModel.flushProgress()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler {
        if (!barsVisible) barsVisible = true else onBack()
    }

    val activeDoc = ui.document?.takeIf { it.chapterId == ui.chapterId }
    val engines = remember(activeDoc) {
        if (activeDoc == null) {
            emptyList()
        } else {
            activeDoc.translations.filterValues { it.isNotEmpty() }.keys.sortedBy { it.ordinal }
        }
    }
    val entries = remember(activeDoc, settings.translationMode, settings.translationEngine, engines) {
        if (activeDoc == null) emptyList() else buildRenderEntries(activeDoc, settings, engines)
    }
    LaunchedEffect(ui.navSeq) { displayFraction.floatValue = 0f }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        when {
            activeDoc == null && ui.error != null && !ui.loading -> ReaderError(
                palette = palette,
                message = ui.error ?: "章节加载失败",
                onRetry = viewModel::retry,
                onBack = onBack,
                modifier = Modifier.fillMaxSize(),
            )

            activeDoc == null -> ReaderLoading(palette)

            settings.pageMode == PageMode.PAGED -> PagedReader(
                doc = activeDoc,
                entries = entries,
                palette = palette,
                settings = settings,
                ui = ui,
                initialBlockProvider = viewModel::takePendingBlock,
                onToggleBars = { barsVisible = !barsVisible },
                onBlockVisible = viewModel::onBlockVisible,
                onProgress = { f -> displayFraction.floatValue = f },
                onFraction = viewModel::maybePrefetch,
                onPrevChapterAtEnd = { viewModel.goPrev(atEnd = true) },
                onNextChapter = viewModel::goNext,
                onImageClick = { lightboxUrl = it },
                modifier = Modifier.fillMaxSize(),
            )

            else -> ScrollReader(
                doc = activeDoc,
                entries = entries,
                palette = palette,
                settings = settings,
                ui = ui,
                initialBlockProvider = viewModel::takePendingBlock,
                onToggleBars = { barsVisible = !barsVisible },
                onBlockVisible = viewModel::onBlockVisible,
                onProgress = { f -> displayFraction.floatValue = f },
                onFraction = viewModel::maybePrefetch,
                onPrevChapterAtEnd = { viewModel.goPrev(atEnd = false) },
                onNextChapter = viewModel::goNext,
                onImageClick = { lightboxUrl = it },
                onOpenComments = { showCommentsSheet = true },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Same-chapter refresh / jump: keep the old page underneath but show loading or error above it.
        if (activeDoc != null && ui.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background.copy(alpha = 0.93f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp, color = palette.accent)
                    Spacer(Modifier.height(12.dp))
                    Text("正在加载章节…", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                }
            }
        } else if (activeDoc != null && ui.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background.copy(alpha = 0.96f)),
                contentAlignment = Alignment.Center,
            ) {
                ReaderError(
                    palette = palette,
                    message = ui.error ?: "章节加载失败",
                    onRetry = viewModel::retry,
                    onBack = onBack,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }

        if (activeDoc != null) {
            androidx.compose.animation.AnimatedVisibility(
                visible = barsVisible,
                enter = androidx.compose.animation.slideInVertically(
                    animationSpec = androidx.compose.animation.core.tween(180),
                ) { -it } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)),
                exit = androidx.compose.animation.slideOutVertically(
                    animationSpec = androidx.compose.animation.core.tween(150),
                ) { -it } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                ReaderTopBar(
                    palette = palette,
                    bookTitle = ui.detail?.title ?: key.canonical,
                    chapterTitle = activeDoc.title,
                    onBack = onBack,
                    menuOpen = menuOpen,
                    onMenuOpenChange = { menuOpen = it },
                    bookmarkCount = bookmarks.size,
                    onAddBookmark = viewModel::addBookmark,
                    onOpenBookmarks = { showBookmarksSheet = true },
                    onRefresh = viewModel::refreshChapter,
                    sourceUrl = ui.detail?.sourceUrl,
                    onOpenSource = { url -> openExternal(context, url) },
                    modifier = Modifier,
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = barsVisible,
                enter = androidx.compose.animation.slideInVertically(
                    animationSpec = androidx.compose.animation.core.tween(180),
                ) { it } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)),
                exit = androidx.compose.animation.slideOutVertically(
                    animationSpec = androidx.compose.animation.core.tween(150),
                ) { it } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReaderBottomBar(
                    palette = palette,
                    ui = ui,
                    fractionState = displayFraction,
                    onPrev = { viewModel.goPrev(atEnd = settings.pageMode == PageMode.PAGED) },
                    onNext = viewModel::goNext,
                    onToc = { showTocSheet = true },
                    onSettings = { showSettingsSheet = true },
                    onComments = { showCommentsSheet = true },
                    modifier = Modifier,
                )
            }
        }
    }

    if (showCommentsSheet) {
        SourceCommentSheet(
            bookKey = key,
            chapterId = ui.chapterId,
            sourceUrl = ui.detail?.sourceUrl,
            palette = palette,
            onDismiss = { showCommentsSheet = false },
        )
    }

    if (showTocSheet) {
        TocSheet(
            ui = ui,
            palette = palette,
            onDismiss = { showTocSheet = false },
            onSelect = { id ->
                showTocSheet = false
                viewModel.openChapterFromToc(id)
            },
        )
    }

    if (showBookmarksSheet) {
        BookmarksSheet(
            bookmarks = bookmarks,
            palette = palette,
            currentChapterId = ui.chapterId,
            onDismiss = { showBookmarksSheet = false },
            onSelect = { bookmark ->
                showBookmarksSheet = false
                viewModel.jumpToBookmark(bookmark)
            },
            onDelete = viewModel::removeBookmark,
        )
    }

    if (showSettingsSheet) {
        ReaderSettingsSheet(
            initial = settings,
            availableEngines = engines,
            showTranslation = key.source == SourceId.NOVELIA,
            onDismiss = { showSettingsSheet = false },
            onChange = { next ->
                viewModel.updateSettings { current ->
                    current.copy(
                        theme = next.theme,
                        fontSizeSp = next.fontSizeSp,
                        lineHeight = next.lineHeight,
                        paragraphSpacingDp = next.paragraphSpacingDp,
                        pageMarginDp = next.pageMarginDp,
                        firstLineIndent = next.firstLineIndent,
                        translationMode = next.translationMode,
                        translationEngine = next.translationEngine,
                        pageMode = next.pageMode,
                        pageTurnAnimation = next.pageTurnAnimation,
                        prefetchNextChapter = next.prefetchNextChapter,
                        prefetchCount = next.prefetchCount,
                    )
                }
            },
        )
    }

    lightboxUrl?.let { url ->
        ImageLightbox(url = url, onDismiss = { lightboxUrl = null })
    }
}

@Composable
private fun ScrollReader(
    doc: ChapterDocument,
    entries: List<RenderEntry>,
    palette: ReaderPalette,
    settings: ReaderSettings,
    ui: ReaderUiState,
    initialBlockProvider: () -> Int,
    onToggleBars: () -> Unit,
    onBlockVisible: (Int) -> Unit,
    onProgress: (Float) -> Unit,
    onFraction: (Float) -> Unit,
    onPrevChapterAtEnd: () -> Unit,
    onNextChapter: () -> Unit,
    onImageClick: (String) -> Unit,
    onOpenComments: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val latestUi by rememberUpdatedState(ui)
    LaunchedEffect(ui.navSeq, doc.chapterId) {
        val block = initialBlockProvider()
        val target = if (block > 0) block + 1 else 0
        listState.scrollToItem(target)
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val current = latestUi
                if (current.document?.chapterId == current.chapterId && !current.loading) {
                    onBlockVisible((index - 1).coerceAtLeast(0))
                }
            }
    }
    val fraction by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total <= 1) 0f else (listState.firstVisibleItemIndex.toFloat() / (total - 1)).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(fraction) {
        onProgress(fraction)
        if (fraction >= 0.6f) onFraction(fraction)
    }

    Box(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { onToggleBars() })
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
            contentPadding = PaddingValues(
                start = settings.pageMarginDp.dp,
                end = settings.pageMarginDp.dp,
                top = 88.dp,
                bottom = 128.dp,
            ),
        ) {
            item(key = "chapter_header_${doc.chapterId}") {
                Text(
                    text = ui.detail?.title ?: doc.key.canonical,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = doc.title,
                    color = palette.text,
                    fontSize = 22.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                Spacer(Modifier.height(16.dp))
            }
            itemsIndexed(
                items = entries,
                key = { index, _ -> "${doc.chapterId}_$index" },
            ) { _, entry ->
                RenderEntryView(entry, settings, palette, onImageClick)
            }
            item(key = "chapter_end_${doc.chapterId}") {
                ChapterEnd(ui = ui, palette = palette, onOpenComments = onOpenComments)
            }
        }
    }
}

@Composable
private fun PagedReader(
    doc: ChapterDocument,
    entries: List<RenderEntry>,
    palette: ReaderPalette,
    settings: ReaderSettings,
    ui: ReaderUiState,
    initialBlockProvider: () -> Int,
    onToggleBars: () -> Unit,
    onBlockVisible: (Int) -> Unit,
    onProgress: (Float) -> Unit,
    onFraction: (Float) -> Unit,
    onPrevChapterAtEnd: () -> Unit,
    onNextChapter: () -> Unit,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val insets = WindowInsets.systemBars.asPaddingValues()
        val topInset = insets.calculateTopPadding()
        val bottomInset = insets.calculateBottomPadding()
        val hPad = settings.pageMarginDp.dp
        val vPad = 14.dp
        val widthPx = with(density) { (maxWidth - hPad * 2).roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) {
            (maxHeight - topInset - bottomInset - vPad * 2).roundToPx()
        }.coerceAtLeast(1)
        val spacingPx = with(density) { settings.paragraphSpacingDp.dp.roundToPx() }
        val spacingDp = settings.paragraphSpacingDp.dp
        val measure = rememberTextMeasure(widthPx, settings)
        val pages by produceState<PaginatedChapter?>(
            initialValue = null,
            entries,
            widthPx,
            heightPx,
            spacingPx,
            measure,
        ) {
            value = withContext(Dispatchers.Default) {
                paginateChapter(entries, heightPx, spacingPx, measure)
            }
        }
        val chapter = pages ?: run {
            Box(Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        val contentCount = chapter.pages.size
        val pagerState = rememberPagerState(initialPage = 0) { contentCount.coerceAtLeast(1) }
        val initialBlock = remember(ui.navSeq) { initialBlockProvider() }
        val coroutineScope = rememberCoroutineScope()
        val currentPrev by rememberUpdatedState(onPrevChapterAtEnd)
        val currentNext by rememberUpdatedState(onNextChapter)
        val currentToggle by rememberUpdatedState(onToggleBars)

        LaunchedEffect(chapter, ui.navSeq) {
            val target = when {
                initialBlock < 0 -> (contentCount - 1).coerceAtLeast(0)
                initialBlock > 0 -> chapter.pageForEntry(initialBlock)
                else -> 0
            }
            pagerState.scrollToPage(target.coerceIn(0, (contentCount - 1).coerceAtLeast(0)))
        }

        val currentPage = pagerState.currentPage
        LaunchedEffect(currentPage, contentCount, chapter) {
            val contentIndex = currentPage.coerceIn(0, (contentCount - 1).coerceAtLeast(0))
            val entry = chapter.pages.getOrNull(contentIndex)?.items?.firstOrNull()?.entryIndex ?: 0
            onBlockVisible(entry)
            val fraction = if (currentPage >= contentCount - 1) {
                1f
            } else {
                ((contentIndex + 0.5f) / contentCount.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            onProgress(fraction)
            if (fraction >= 0.6f) onFraction(fraction)
        }

        val overscrollState = remember { floatArrayOf(0f, 0f) } // [0]=累积偏移 [1]=本帧时间戳标记冷却
        val canGoNextState by rememberUpdatedState(ui.canNext && !ui.loading)
        val goNextState by rememberUpdatedState(onNextChapter)
        val contentCountState by rememberUpdatedState(contentCount)
        LaunchedEffect(ui.navSeq, ui.chapterId) { overscrollState[0] = 0f }
        val chapterSwitchConnection = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                    // available.x < 0 表示用户在最后一页继续向左拖动期望翻下一页且 Pager 已到边界无法消费
                    val lastPage = pagerState.currentPage >= contentCountState - 1
                    if (!lastPage || !canGoNextState) {
                        overscrollState[0] = 0f
                        return Offset.Zero
                    }
                    if (available.x < -0.5f) {
                        overscrollState[0] += -available.x
                        if (overscrollState[0] > 240f) {
                            overscrollState[0] = -200f // 防止同一轮滑动重复触发
                            goNextState()
                            return available
                        }
                    } else if (available.x > 0.5f) {
                        overscrollState[0] = (overscrollState[0] + available.x).coerceAtMost(0f)
                    }
                    return Offset.Zero
                }
            }
        }
        Box(Modifier.fillMaxSize().nestedScroll(chapterSwitchConnection)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val width = size.width
                            val pagesNow = contentCount - 1
                            val page = pagerState.currentPage
                            when {
                                offset.x < width * 0.28f -> {
                                    if (page > 0) {
                                        coroutineScope.launch {
                                            if (settings.pageTurnAnimation == PageTurnAnimation.NONE) pagerState.scrollToPage(page - 1)
                                            else pagerState.animateScrollToPage(page - 1)
                                        }
                                    } else {
                                        currentPrev()
                                    }
                                }

                                offset.x > width * 0.72f -> {
                                    if (page < pagesNow) {
                                        coroutineScope.launch {
                                            if (settings.pageTurnAnimation == PageTurnAnimation.NONE) pagerState.scrollToPage(page + 1)
                                            else pagerState.animateScrollToPage(page + 1)
                                        }
                                    } else if (ui.canNext && !ui.loading) {
                                        currentNext()
                                    }
                                }

                                else -> currentToggle()
                            }
                        }
                    },
            ) { pageIndex ->
                val anim = settings.pageTurnAnimation
                // 仅在翻页方向跨过 0 时改变层级的布尔值，避免拖动过程中逐帧触发整页文字重组
                val coverAbove by remember(anim) {
                    androidx.compose.runtime.derivedStateOf { pagerState.currentPageOffsetFraction > 0f }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (anim == PageTurnAnimation.COVER && coverAbove) 1f else 0f)
                        .graphicsLayer {
                            val pos = (pageIndex - pagerState.currentPage) + pagerState.currentPageOffsetFraction
                            val unit = size.width
                            val absPos = abs(pos).coerceIn(0f, 1f)
                            when (anim) {
                                PageTurnAnimation.SLIDE, PageTurnAnimation.NONE -> Unit
                                PageTurnAnimation.FADE -> {
                                    translationX = -pos * unit
                                    alpha = (1f - absPos).coerceIn(0f, 1f)
                                }
                                PageTurnAnimation.DEPTH -> {
                                    val s = 1f - 0.12f * absPos
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - 0.45f * absPos).coerceIn(0f, 1f)
                                    translationX = -pos * unit * 0.35f
                                }
                                PageTurnAnimation.COVER -> {
                                    // 旧页轻微缩退，新页按原轨迹覆盖滑入；全程不透明避免文字叠影
                                    scaleX = 1f - 0.07f * absPos
                                    scaleY = 1f - 0.07f * absPos
                                }
                            }
                        }
                        .background(palette.background)
                        .padding(horizontal = hPad)
                        .padding(top = topInset + vPad, bottom = bottomInset + vPad),
                ) {
                    run {
                        val page = chapter.pages[pageIndex]
                        val single = page.items.singleOrNull()
                        if (single is PageItem.Image) {
                            ReaderAsyncImage(
                                url = single.url,
                                headers = single.headers,
                                contentScale = ContentScale.Fit,
                                intrinsicHeight = false,
                                palette = palette,
                                onImageClick = onImageClick,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.surface)
                                    .padding(4.dp),
                            )
                        } else {
                            Column(Modifier.fillMaxSize()) {
                                page.items.forEachIndexed { index, item ->
                                    if (index > 0) Spacer(Modifier.height(spacingDp))
                                    when (item) {
                                        is PageItem.Text -> PageTextItem(item, settings, palette)
                                        is PageItem.Image -> ReaderAsyncImage(
                                            url = item.url,
                                            headers = item.headers,
                                            contentScale = ContentScale.Fit,
                                            intrinsicHeight = false,
                                            palette = palette,
                                            onImageClick = onImageClick,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageTextItem(item: PageItem.Text, settings: ReaderSettings, palette: ReaderPalette) {
    val bodySize = settings.fontSizeSp
    if (item.kind == PageTextKind.TRANSLATION) {
        val size = (bodySize * 0.92f).coerceAtLeast(11f)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(palette.accent.copy(alpha = 0.55f)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = item.text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = palette.text.copy(alpha = 0.78f),
                    fontSize = size.sp,
                    lineHeight = (size * settings.lineHeight).sp,
                    letterSpacing = 0.2.sp,
                ),
            )
        }
    } else {
        Text(
            text = item.text,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = palette.text,
                fontSize = bodySize.sp,
                lineHeight = (bodySize * settings.lineHeight).sp,
                letterSpacing = 0.2.sp,
                textIndent = if (item.indentFirstLine) {
                    TextIndent(firstLine = (bodySize * 2).sp)
                } else {
                    TextIndent.None
                },
            ),
        )
    }
}

@Composable
private fun RenderEntryView(
    entry: RenderEntry,
    settings: ReaderSettings,
    palette: ReaderPalette,
    onImageClick: (String) -> Unit,
) {
    val primary = entry.primary
    val secondary = entry.secondary
    when (primary) {
        is Block.Text -> {
            if (secondary is Block.Text) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = settings.paragraphSpacingDp.dp),
                ) {
                    BodyText(text = primary.text, settings = settings, palette = palette, bottomPadding = 4f)
                    Row(
                        modifier = Modifier
                            .height(IntrinsicSize.Min)
                            .padding(start = 2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(palette.accent.copy(alpha = 0.55f)),
                        )
                        Spacer(Modifier.width(9.dp))
                        BodyText(
                            text = secondary.text,
                            settings = settings,
                            palette = palette,
                            bottomPadding = 0f,
                            color = palette.text.copy(alpha = 0.80f),
                            fontScale = 0.94f,
                        )
                    }
                }
            } else {
                BodyText(text = primary.text, settings = settings, palette = palette)
            }
        }

        is Block.Image -> {
            ReaderAsyncImage(
                url = primary.url,
                headers = primary.headers,
                contentScale = ContentScale.FillWidth,
                intrinsicHeight = true,
                palette = palette,
                onImageClick = onImageClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = settings.paragraphSpacingDp.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surface),
            )
        }
    }
}

// 跨域第三方图床（如 imgur.la）带 esjzone Referer 会返回 403 防盗链；旧缓存章节也可能存了错误 Referer，
// 统一在请求前清洗：非同站 Referer 一律剥掉（pixiv 图床特殊指定），无需清缓存即可生效。
internal fun sanitizeImageHeaders(url: String, raw: Map<String, String>): Map<String, String> {
    val urlHost = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
    if (urlHost.contains("pximg.net")) return mapOf("Referer" to "https://www.pixiv.net/")
    if (raw.isEmpty()) return raw
    val refEntry = raw.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) } ?: return raw
    val refHost = runCatching { java.net.URI(refEntry.value).host.orEmpty().lowercase() }.getOrDefault("")
    val refBase = refHost.split('.').takeLast(2).joinToString(".")
    val urlBase = urlHost.split('.').takeLast(2).joinToString(".")
    val sameSite = refHost.isNotEmpty() && urlHost.isNotEmpty() &&
        (refBase == urlBase || (refHost.contains("esjzone") && urlHost.contains("esjzone")))
    return if (sameSite) raw else raw.filterKeys { !it.equals("Referer", ignoreCase = true) }
}

@Composable
private fun ReaderAsyncImage(
    url: String,
    headers: Map<String, String>,
    contentScale: ContentScale,
    intrinsicHeight: Boolean,
    palette: ReaderPalette,
    onImageClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var retry by remember(url) { mutableIntStateOf(0) }
    var status by remember(url, retry) { mutableStateOf("loading") } // loading / done / error
    val request = remember(url, retry) {
        val clean = sanitizeImageHeaders(url, headers)
        val nh = NetworkHeaders.Builder().apply {
            clean.forEach { (k, v) -> add(k, v) }
        }.build()
        ImageRequest.Builder(context).data(url).httpHeaders(nh).build()
    }

    val rootModifier = if (intrinsicHeight) {
        if (status == "done") modifier else modifier.heightIn(min = 140.dp)
    } else {
        modifier
    }

    Box(modifier = rootModifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            model = request,
            contentDescription = "插图",
            contentScale = contentScale,
            onSuccess = { status = "done" },
            onError = { state ->
                android.util.Log.e("ReaderImg", "load failed url=$url headers=$headers", state.result.throwable)
                status = "error"
            },
            modifier = (if (intrinsicHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .then(if (status == "done") Modifier.clickable { onImageClick(url) } else Modifier),
        )
        if (status == "loading") {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = palette.text.copy(alpha = 0.55f),
            )
        } else if (status == "error") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .background(palette.surface)
                    .clickable { retry++ }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("插图加载失败", style = MaterialTheme.typography.bodySmall, color = palette.text.copy(alpha = 0.8f))
                Text("点击重试", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun BodyText(
    text: String,
    settings: ReaderSettings,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    bottomPadding: Float = settings.paragraphSpacingDp,
    color: Color = palette.text,
    fontScale: Float = 1f,
) {
    val fontSize = settings.fontSizeSp * fontScale
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomPadding.dp),
        style = MaterialTheme.typography.bodyLarge.copy(
            color = color,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * settings.lineHeight).sp,
            letterSpacing = 0.2.sp,
            textIndent = if (settings.firstLineIndent) {
                TextIndent(firstLine = (fontSize * 2).sp)
            } else {
                TextIndent.None
            },
        ),
    )
}

@Composable
private fun ChapterEnd(
    ui: ReaderUiState,
    palette: ReaderPalette,
    onOpenComments: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
        Spacer(Modifier.height(16.dp))
        Text("本章完", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
        if (ui.keySourceSupportsComments()) {
            Spacer(Modifier.height(12.dp))
            Surface(
                onClick = onOpenComments,
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.divider),
            ) {
                Text(
                    text = "查看本章源站讨论",
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun ReaderUiState.keySourceSupportsComments(): Boolean =
    document?.key?.source?.let { it != SourceId.LOCAL } == true

@Composable
private fun ReaderTopBar(
    palette: ReaderPalette,
    bookTitle: String,
    chapterTitle: String,
    onBack: () -> Unit,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    bookmarkCount: Int,
    onAddBookmark: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onRefresh: () -> Unit,
    sourceUrl: String?,
    onOpenSource: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = palette.surface,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = palette.text)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = chapterTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onOpenBookmarks) {
                Icon(Icons.Outlined.BookmarkBorder, contentDescription = "书签", tint = palette.text)
            }
            Box {
                IconButton(onClick = { onMenuOpenChange(true) }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "更多", tint = palette.text)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                    DropdownMenuItem(
                        text = { Text("添加书签") },
                        onClick = {
                            onMenuOpenChange(false)
                            onAddBookmark()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (bookmarkCount > 0) "书签列表（$bookmarkCount）" else "书签列表") },
                        onClick = {
                            onMenuOpenChange(false)
                            onOpenBookmarks()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("刷新本章") },
                        onClick = {
                            onMenuOpenChange(false)
                            onRefresh()
                        },
                    )
                    if (!sourceUrl.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("打开原站") },
                            onClick = {
                                onMenuOpenChange(false)
                                onOpenSource(sourceUrl)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderProgressLine(
    fractionState: androidx.compose.runtime.State<Float>,
    chapterText: String,
    palette: ReaderPalette,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = chapterText,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${(fractionState.value * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
        )
    }
    Spacer(Modifier.height(5.dp))
    LinearProgressIndicator(
        progress = { fractionState.value },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
        color = palette.accent,
        trackColor = palette.divider,
    )
}

@Composable
private fun ReaderBottomBar(
    palette: ReaderPalette,
    ui: ReaderUiState,
    fractionState: androidx.compose.runtime.State<Float>,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    onComments: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = palette.surface,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            ReaderProgressLine(fractionState = fractionState, chapterText = if (ui.chapterTotal > 0) "第 ${ui.chapterIndex + 1} / ${ui.chapterTotal} 章" else "章节进度", palette = palette)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarAction("上一章", enabled = ui.canPrev && !ui.loading, palette = palette, onClick = onPrev)
                BarAction("目录", enabled = true, palette = palette, onClick = onToc)
                BarAction("评论", enabled = ui.keySourceSupportsComments() && !ui.loading, palette = palette, onClick = onComments)
                BarAction("下一章", enabled = ui.canNext && !ui.loading, palette = palette, onClick = onNext)
                BarAction("排版 Aa", enabled = true, palette = palette, onClick = onSettings)
            }
        }
    }
}

@Composable
private fun BarAction(
    label: String,
    enabled: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (enabled) palette.text else palette.secondaryText.copy(alpha = 0.4f),
        maxLines = 1,
    )
}

@Composable
private fun ReaderLoading(palette: ReaderPalette) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp, color = palette.accent)
            Spacer(Modifier.height(12.dp))
            Text("正在加载章节…", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
        }
    }
}

@Composable
private fun ReaderError(
    palette: ReaderPalette,
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "章节加载失败",
            color = palette.text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(text = message, color = palette.secondaryText, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.background),
            ) { Text("重试") }
            TextButton(onClick = onBack) { Text("返回", color = palette.secondaryText) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(
    ui: ReaderUiState,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val detail = ui.detail
    val rows = remember(detail) {
        buildList {
            detail?.groups?.forEachIndexed { groupIndex, group ->
                if (group.title != null || detail.groups.size > 1) {
                    add(TocRow.Header(groupIndex, group.title ?: "正文", group.chapters.size))
                }
                group.chapters.forEach { add(TocRow.Item(it)) }
            }
        }
    }
    var query by remember { mutableStateOf("") }
    val filtered = remember(rows, query) {
        val q = query.trim()
        if (q.isEmpty()) rows else rows.filterIsInstance<TocRow.Item>().filter { it.chapter.title.contains(q, ignoreCase = true) }
    }
    val currentRow = remember(rows, ui.chapterId) {
        rows.indexOfFirst { it is TocRow.Item && it.chapter.id == ui.chapterId }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentRow - 2).coerceAtLeast(0))
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = palette.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("目录", style = MaterialTheme.typography.titleLarge, color = palette.text)
                    Text(
                        text = if (detail != null) "共 ${ui.chapterTotal} 章 · ${detail.title}" else "目录加载中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.background)
                    .padding(horizontal = 9.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text("搜索章节标题", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                            }
                            inner()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "清空", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (rows.isEmpty()) {
                Text(
                    text = "暂无目录信息",
                    modifier = Modifier.padding(vertical = 24.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            } else if (filtered.isEmpty()) {
                Text(
                    text = "没有匹配「${query.trim()}」的章节",
                    modifier = Modifier.padding(vertical = 24.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp),
                    state = if (query.isBlank()) listState else rememberLazyListState(),
                ) {
                    itemsIndexed(
                        items = filtered,
                        key = { index, row ->
                            when (row) {
                                is TocRow.Header -> "toc_h_${row.groupIndex}"
                                is TocRow.Item -> "toc_c_${row.chapter.id}_$index"
                            }
                        },
                    ) { _, row ->
                        when (row) {
                            is TocRow.Header -> Text(
                                text = "${row.title} · ${row.count} 章",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondaryText,
                            )

                            is TocRow.Item -> {
                                val current = row.chapter.id == ui.chapterId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (current) palette.accent.copy(alpha = 0.12f) else Color.Transparent)
                                        .clickable { onSelect(row.chapter.id) }
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${row.chapter.index + 1}",
                                        modifier = Modifier.width(36.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                    )
                                    Text(
                                        text = row.chapter.title,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (current) palette.accent else palette.text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (current) {
                                        Text("当前", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(
                Modifier
                    .navigationBarsPadding()
                    .height(12.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    palette: ReaderPalette,
    currentChapterId: String,
    onDismiss: () -> Unit,
    onSelect: (Bookmark) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = palette.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Text("书签", style = MaterialTheme.typography.titleLarge, color = palette.text)
            Text(
                text = if (bookmarks.isEmpty()) "暂无书签" else "共 ${bookmarks.size} 个 · 点击跳转到对应位置",
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )
            Spacer(Modifier.height(10.dp))
            if (bookmarks.isEmpty()) {
                Text(
                    text = "阅读时点击右上角「⋮ → 添加书签」，或点书签图标，即可记录当前段落位置。",
                    modifier = Modifier.padding(vertical = 24.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp),
                ) {
                    items(bookmarks, key = { it.id }) { bookmark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(bookmark) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BookmarkBorder,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = bookmark.chapterTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (bookmark.chapterId == currentChapterId) palette.accent else palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = bookmark.preview.ifBlank { "第 ${bookmark.chapterIndex + 1} 章" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onDelete(bookmark.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除书签",
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                    }
                }
            }
            Spacer(
                Modifier
                    .navigationBarsPadding()
                    .height(12.dp),
            )
        }
    }
}

@Composable
private fun ImageLightbox(url: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val transformState = rememberTransformableState { zoomChange, panChange, _ ->
            scale = (scale * zoomChange).coerceIn(1f, 4f)
            offset = if (scale > 1f) offset + panChange else Offset.Zero
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onDismiss() },
                        onDoubleTap = {
                            if (scale > 1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.2f
                            }
                        },
                    )
                }
                .transformable(transformState),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = "插图",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(8.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(
    initial: ReaderSettings,
    availableEngines: List<TranslationEngine>,
    showTranslation: Boolean,
    onDismiss: () -> Unit,
    onChange: (ReaderSettings) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("阅读排版", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(14.dp))
            ReaderSettingsPanel(
                settings = draft,
                onChange = { next ->
                    draft = next
                    onChange(next)
                },
                availableEngines = availableEngines,
                showTranslation = showTranslation,
            )
            Spacer(
                Modifier
                    .navigationBarsPadding()
                    .height(16.dp),
            )
        }
    }
}
