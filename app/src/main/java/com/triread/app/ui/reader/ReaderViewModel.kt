package com.triread.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.data.local.ReaderSettingsStore
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.Block
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.Bookmark
import com.triread.app.domain.model.ChapterDocument
import com.triread.app.domain.model.ChapterRef
import com.triread.app.domain.model.ReaderSettings
import com.triread.app.domain.repository.BookmarkRepository
import com.triread.app.domain.repository.BookRepository
import com.triread.app.domain.repository.ChapterRepository
import com.triread.app.domain.repository.ShelfRepository
import com.triread.app.domain.source.SourceError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 计算当前章节之后需要预缓存的目标章节 ID 列表（纯函数）。 */
internal object PrefetchPlanner {
    fun plan(chapterIds: List<String>, currentId: String, count: Int): List<String> {
        if (count <= 0 || chapterIds.isEmpty() || currentId.isBlank()) return emptyList()
        val index = chapterIds.indexOf(currentId)
        if (index < 0) return emptyList()
        return chapterIds.subList(index + 1, (index + 1 + count.coerceIn(1, 10)).coerceAtMost(chapterIds.size))
            .toList()
            .distinct()
    }
}

data class ReaderUiState(
    val detail: BookDetail? = null,
    val chapterId: String = "",
    val document: ChapterDocument? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val needsVerification: Boolean = false,
    val chapterIndex: Int = 0,
    val chapterTotal: Int = 0,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    /** Increments on every chapter open/jump so the UI can restore positions reliably. */
    val navSeq: Int = 0,
)

class ReaderViewModel(
    private val bookRepository: BookRepository,
    private val chapterRepository: ChapterRepository,
    private val shelfRepository: ShelfRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val settingsStore: ReaderSettingsStore,
    private val saveScope: CoroutineScope,
    val key: BookKey,
    initialChapterId: String,
) : ViewModel() {

    private val _ui = MutableStateFlow(ReaderUiState(chapterId = initialChapterId))
    val ui: StateFlow<ReaderUiState> = _ui.asStateFlow()

    val settings: StateFlow<ReaderSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, ReaderSettings())

    val bookmarks: StateFlow<List<Bookmark>> = bookmarkRepository.observe(key.canonical)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var pendingBlock: Int = 0
    private var latestBlock: Int = 0
    private var lastSaved: String? = null
    private var activePrefetchKey: String? = null
    private val _prefetchedAheadCount = MutableStateFlow(0)
    /** 当前窗口已确认的后续预缓存章节数（供界面展示缓存进度）。 */
    val prefetchedAheadCount: StateFlow<Int> = _prefetchedAheadCount.asStateFlow()

    init {
        loadDetail()
        if (initialChapterId.isNotBlank()) {
            viewModelScope.launch {
                val saved = runCatching { shelfRepository.get(key.canonical) }.getOrNull()
                val restoreBlock = if (saved?.lastChapterId == initialChapterId) saved.lastBlockIndex else 0
                openChapter(initialChapterId, initialBlock = restoreBlock.coerceAtLeast(0), force = false)
            }
        }
        viewModelScope.launch {
            settings.drop(1).collect { s ->
                if (!s.prefetchNextChapter) {
                    prefetchJob?.cancel()
                    activePrefetchKey = null
                    _prefetchedAheadCount.value = 0
                } else if (!_ui.value.loading) {
                    startPrefetchWindow(restart = true)
                }
            }
        }
    }

    private fun loadDetail() {
        viewModelScope.launch {
            val cached = bookRepository.cachedDetail(key)
            if (cached != null) applyDetail(cached)
            runCatching { bookRepository.detail(key) }
                .onSuccess { applyDetail(it) }
        }
    }

    private fun applyDetail(detail: BookDetail) {
        _ui.value = _ui.value.copy(detail = detail).withNav()
        // 目录晚于首章正文到达时，补齐后续 N 章的预缓存窗口。
        if (!_ui.value.loading && _ui.value.document != null) {
            startPrefetchWindow(restart = true)
        }
    }

    fun openChapter(chapterId: String, initialBlock: Int = 0, force: Boolean = false) {
        if (chapterId.isBlank()) return
        loadJob?.cancel()
        prefetchJob?.cancel()
        activePrefetchKey = null
        _prefetchedAheadCount.value = 0
        pendingBlock = initialBlock
        latestBlock = initialBlock
        lastSaved = null
        _ui.value = _ui.value.copy(
            chapterId = chapterId,
            loading = true,
            refreshing = force,
            error = null,
            needsVerification = false,
            navSeq = _ui.value.navSeq + 1,
        ).withNav()
        loadJob = viewModelScope.launch {
            try {
                val doc = chapterRepository.chapter(key, chapterId, forceRefresh = force)
                if (_ui.value.chapterId != chapterId) return@launch
                _ui.value = _ui.value.copy(
                    document = doc,
                    loading = false,
                    refreshing = false,
                    error = null,
                    needsVerification = false,
                ).withNav()
                saveProgress(doc, initialBlock.coerceAtLeast(0))
                // 首章就绪后立即在后台串行预缓存后续 N 章，翻章零等待。
                startPrefetchWindow(restart = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourceError) {
                if (_ui.value.chapterId != chapterId) return@launch
                com.triread.app.util.AppLog.w("Reader", "章节加载失败 ${key.canonical}#$chapterId：${e.message}")
                _ui.value = _ui.value.copy(
                    loading = false,
                    refreshing = false,
                    error = e.message ?: "章节加载失败",
                    needsVerification = e is SourceError.NeedsVerification,
                ).withNav()
            } catch (e: Exception) {
                if (_ui.value.chapterId != chapterId) return@launch
                com.triread.app.util.AppLog.e("Reader", "章节加载异常 ${key.canonical}#$chapterId", e)
                _ui.value = _ui.value.copy(
                    loading = false,
                    refreshing = false,
                    error = "章节加载异常：${e.javaClass.simpleName}",
                ).withNav()
            }
        }
    }

    fun retry() {
        if (_ui.value.detail == null) loadDetail()
        openChapter(_ui.value.chapterId, initialBlock = latestBlock, force = true)
    }

    fun refreshChapter() {
        openChapter(_ui.value.chapterId, initialBlock = latestBlock, force = true)
    }

    fun openChapterFromToc(chapterId: String, blockIndex: Int = 0) {
        openChapter(chapterId, initialBlock = blockIndex.coerceAtLeast(0))
    }

    /** [atEnd] opens the previous chapter on its last page (used by paged mode when paging back). */
    fun goPrev(atEnd: Boolean = false) {
        val state = _ui.value
        val target = neighborId(state, delta = -1) ?: return
        openChapter(target, initialBlock = if (atEnd) -1 else 0)
    }

    fun goNext() {
        val state = _ui.value
        val target = neighborId(state, delta = 1) ?: return
        openChapter(target)
    }

    private fun neighborId(state: ReaderUiState, delta: Int): String? {
        val chapters = state.detail?.chapters.orEmpty()
        val index = chapters.indexOfFirst { it.id == state.chapterId }
        if (index >= 0) {
            val targetIndex = index + delta
            if (targetIndex in chapters.indices) return chapters[targetIndex].id
            return null
        }
        val doc = state.document ?: return null
        return if (delta < 0) doc.prevId else doc.nextId
    }

    /** Returns the block index (or -1 = last page) to restore once, then clears it. */
    fun takePendingBlock(): Int {
        val block = pendingBlock
        pendingBlock = 0
        return block
    }

    fun onBlockVisible(index: Int) {
        val block = index.coerceAtLeast(0)
        latestBlock = block
        val doc = activeDocument() ?: return
        val marker = "${doc.chapterId}#$block"
        if (marker == lastSaved) return
        lastSaved = marker
        saveProgress(doc, block)
    }

    fun maybePrefetch(fraction: Float) {
        if (!settings.value.prefetchNextChapter) return
        if (fraction < 0.25f) return
        // 阅读进度回调只负责在任务未运行时兜底启动，不打断正在进行的预取队列。
        startPrefetchWindow(restart = false)
    }

    private fun startPrefetchWindow(restart: Boolean) {
        val st = settings.value
        if (!st.prefetchNextChapter) return
        val count = st.prefetchCount.coerceIn(1, 10)
        val state = _ui.value
        val chapters = state.detail?.chapters.orEmpty()
        val ids = chapters.map { it.id }
        // 候选窗口放宽到 4 倍：自动跳过插图章节、不支持章节或单章网络失败，直到凑满 N 章可用缓存。
        val candidates = PrefetchPlanner.plan(ids, state.chapterId, count * 4)
        val anchorChapterId = state.chapterId
        val chainStartId: String? = if (candidates.isEmpty()) neighborId(state, delta = 1) else null
        if (candidates.isEmpty() && chainStartId.isNullOrBlank()) return
        val windowKey = "$anchorChapterId|$count|${candidates.size}|${chainStartId}"
        if (!restart && activePrefetchKey == windowKey && prefetchJob?.isActive == true) return
        activePrefetchKey = windowKey
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // 稍作延迟再开始，避免与当前章首次渲染、进度写库争抢资源。
            kotlinx.coroutines.delay(300)
            var done = 0
            var consecutiveNetErrors = 0
            suspend fun handleOne(id: String): Boolean {
                val cached = runCatching { chapterRepository.isFreshCached(key, id) }.getOrDefault(false)
                if (cached) return true
                val ok = prefetchOne(id)
                consecutiveNetErrors = if (ok) 0 else consecutiveNetErrors + 1
                return ok
            }
            if (candidates.isNotEmpty()) {
                for (id in candidates) {
                    if (done >= count) break
                    ensureActive()
                    if (_ui.value.chapterId != anchorChapterId || consecutiveNetErrors >= 4) break
                    val ok = runCatching { handleOne(id) }.getOrDefault(false)
                    if (ok) {
                        done++
                        _prefetchedAheadCount.value = done
                    }
                    // 已缓存的候选快速扫过，真实请求后稍作间隔防源站限流。
                    kotlinx.coroutines.delay(if (ok && runCatching { chapterRepository.isFreshCached(key, id) }.getOrDefault(false)) 20 else 320)
                }
            } else {
                // 无可用目录列表时沿正文 nextId 逐跳向后预取（遇到链断或失败即停）。
                val visited = hashSetOf(anchorChapterId)
                var nextId: String? = chainStartId
                while (nextId != null && done < count) {
                    ensureActive()
                    if (_ui.value.chapterId != anchorChapterId || nextId in visited) break
                    visited.add(nextId)
                    val doc = runCatching { chapterRepository.chapter(key, nextId) }.getOrNull()
                    if (doc != null) {
                        done++
                        _prefetchedAheadCount.value = done
                        nextId = doc.nextId?.takeIf { it.isNotBlank() }
                    } else {
                        break
                    }
                    kotlinx.coroutines.delay(350)
                }
            }
        }
    }

    private suspend fun prefetchOne(id: String): Boolean {
        val cached = runCatching { chapterRepository.isFreshCached(key, id) }.getOrDefault(false)
        if (cached) return true
        return runCatching { chapterRepository.chapter(key, id) }.isSuccess
    }

    fun flushProgress() {
        val state = _ui.value
        val doc = activeDocument() ?: return
        val block = latestBlock
        val detail = state.detail
        val chapterIndex = chapterIndexOf(state, doc.chapterId)
        saveScope.launch {
            runCatching {
                shelfRepository.saveProgress(
                    key = key,
                    detail = detail,
                    chapterId = doc.chapterId,
                    chapterTitle = doc.title,
                    chapterIndex = chapterIndex,
                    blockIndex = block,
                )
            }
        }
    }

    private fun saveProgress(doc: ChapterDocument, blockIndex: Int) {
        val state = _ui.value
        val detail = state.detail
        val chapterIndex = chapterIndexOf(state, doc.chapterId)
        viewModelScope.launch {
            runCatching {
                shelfRepository.saveProgress(
                    key = key,
                    detail = detail,
                    chapterId = doc.chapterId,
                    chapterTitle = doc.title,
                    chapterIndex = chapterIndex,
                    blockIndex = blockIndex.coerceAtLeast(0),
                )
            }
        }
    }

    private fun chapterIndexOf(state: ReaderUiState, chapterId: String): Int {
        val chapters: List<ChapterRef> = state.detail?.chapters.orEmpty()
        val index = chapters.indexOfFirst { it.id == chapterId }
        return if (index >= 0) index else state.chapterIndex.coerceAtLeast(0)
    }

    fun addBookmark() {
        val state = _ui.value
        val doc = activeDocument() ?: return
        val block = latestBlock.coerceAtLeast(0)
        val preview = bookmarkPreview(doc, block)
        val chapterIndex = chapterIndexOf(state, doc.chapterId)
        viewModelScope.launch {
            val result = runCatching {
                bookmarkRepository.add(
                    key = key,
                    chapterId = doc.chapterId,
                    chapterTitle = doc.title,
                    chapterIndex = chapterIndex,
                    blockIndex = block,
                    preview = preview,
                )
            }
            val message = when {
                result.isFailure -> "添加书签失败"
                result.getOrNull() == -1L -> "这个位置已经有书签了"
                else -> "已添加书签"
            }
            _events.tryEmit(message)
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { bookmarkRepository.remove(id) }
    }

    fun jumpToBookmark(bookmark: Bookmark) {
        openChapter(bookmark.chapterId, initialBlock = bookmark.blockIndex)
    }

    private fun bookmarkPreview(doc: ChapterDocument, block: Int): String {
        val blocks = doc.original
        val direct = (blocks.getOrNull(block) as? Block.Text)?.text
        val fallback = blocks.drop(block).filterIsInstance<Block.Text>().firstOrNull()?.text
            ?: (blocks.getOrNull(block.coerceAtMost(blocks.lastIndex)) as? Block.Text)?.text
        return (direct ?: fallback ?: doc.title).replace(Regex("\\s+"), " ").trim()
    }

    private fun activeDocument(): ChapterDocument? {
        val state = _ui.value
        return state.document?.takeIf { it.chapterId == state.chapterId }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    private fun ReaderUiState.withNav(): ReaderUiState {
        val chapters = detail?.chapters.orEmpty()
        val index = chapters.indexOfFirst { it.id == chapterId }
        val doc = document
        val canPrev: Boolean
        val canNext: Boolean
        if (index >= 0) {
            canPrev = index > 0
            canNext = index < chapters.lastIndex
        } else {
            canPrev = !doc?.prevId.isNullOrBlank()
            canNext = !doc?.nextId.isNullOrBlank()
        }
        return copy(
            canPrev = canPrev,
            canNext = canNext,
            chapterIndex = if (index >= 0) index else chapterIndex,
            chapterTotal = chapters.size,
        )
    }

    companion object {
        fun factory(
            container: AppContainer,
            key: BookKey,
            chapterId: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    bookRepository = container.bookRepository,
                    chapterRepository = container.chapterRepository,
                    shelfRepository = container.shelfRepository,
                    bookmarkRepository = container.bookmarkRepository,
                    settingsStore = container.settingsStore,
                    saveScope = container.applicationScope,
                    key = key,
                    initialChapterId = chapterId,
                )
            }
        }
    }
}
