package com.triread.app.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.DISCOVER_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.repository.CatalogRepository
import com.triread.app.domain.repository.CatalogResult
import com.triread.app.domain.source.SourceError
import com.triread.app.data.local.ReaderSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SourceSectionState(
    val items: List<BookSummary> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val needsVerification: Boolean = false,
    val notice: String? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val totalPages: Int? = null,
    val loadedOnce: Boolean = false,
)

data class DiscoverUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val tab: SourceId? = null,
    val sections: Map<SourceId, SourceSectionState> = emptyMap(),
    val history: List<String> = emptyList(),
    val esjPath: String = "/list/1/",
    val noveliaSort: Int = 1,
    val noveliaType: Int = 0,
    val hideAdult: Boolean = true,
) {
    val isSearch: Boolean get() = submittedQuery.isNotBlank()
    fun section(source: SourceId): SourceSectionState = sections[source] ?: SourceSectionState()
}

class DiscoverViewModel(
    private val catalog: CatalogRepository,
    private val settingsStore: ReaderSettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = _state.asStateFlow()

    private var generation: Int = 0
    private val sourceSeq = mutableMapOf<SourceId, Int>()
    private var settingsInitialized = false

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { settings ->
                val wasHidden = _state.value.hideAdult
                _state.update { it.copy(hideAdult = settings.hideAdult) }
                when {
                    !settingsInitialized -> {
                        // Initial load uses the real hideAdult value and runs exactly once.
                        settingsInitialized = true
                        reloadAll()
                    }
                    wasHidden != settings.hideAdult && _state.value.sections.isNotEmpty() -> reloadAll()
                }
            }
        }
        viewModelScope.launch {
            settingsStore.searchHistory.collect { history ->
                _state.update { it.copy(history = history) }
            }
        }
    }

    fun submitSearch(raw: String) {
        val keyword = raw.trim()
        if (keyword.isEmpty()) return
        generation++
        _state.update {
            it.copy(
                query = keyword,
                submittedQuery = keyword,
                sections = emptyMap(),
            )
        }
        viewModelScope.launch { settingsStore.addSearchHistory(keyword) }
        reloadAll()
    }

    fun clearSearch() {
        generation++
        _state.update { it.copy(query = "", submittedQuery = "", sections = emptyMap()) }
        reloadAll()
    }

    fun clearHistory() {
        viewModelScope.launch { settingsStore.clearSearchHistory() }
    }

    fun selectTab(tab: SourceId?) {
        if (_state.value.tab == tab) return
        _state.update { it.copy(tab = tab) }
        val target = tab ?: return
        val section = _state.value.section(target)
        if (!section.loadedOnce && !section.loading) loadSection(target, reset = true)
    }

    fun refresh() {
        generation++
        _state.update { it.copy(sections = emptyMap()) }
        reloadAll()
    }

    fun retry(source: SourceId) {
        // Only restart the requested source; other in-flight sources must keep delivering.
        loadSection(source, reset = true)
    }

    fun loadMore(source: SourceId) {
        val section = _state.value.section(source)
        if (section.loading || section.loadingMore || !section.hasMore) return
        loadSection(source, reset = false, page = section.page + 1)
    }

    fun setEsjPath(path: String) {
        if (_state.value.esjPath == path) return
        _state.update { it.copy(esjPath = path) }
        generation++
        _state.update { it.copy(sections = emptyMap()) }
        reloadAll()
    }

    fun setNoveliaSort(sort: Int) {
        if (_state.value.noveliaSort == sort) return
        _state.update { it.copy(noveliaSort = sort) }
        reloadNovelia()
    }

    fun setNoveliaType(type: Int) {
        if (_state.value.noveliaType == type) return
        _state.update { it.copy(noveliaType = type) }
        reloadNovelia()
    }

    private fun reloadNovelia() {
        _state.update { it.copy(sections = it.sections - SourceId.NOVELIA) }
        loadSection(SourceId.NOVELIA, reset = true)
    }

    private fun reloadAll() {
        val targets = _state.value.tab?.let { listOf(it) } ?: DISCOVER_SOURCES
        targets.forEach { loadSection(it, reset = true) }
    }

    private fun loadSection(source: SourceId, reset: Boolean, page: Int = 0) {
        val snapshot = _state.value
        val token = generation
        val seq = (sourceSeq[source] ?: 0) + 1
        sourceSeq[source] = seq
        _state.update { st ->
            val current = st.section(source)
            val next = if (reset) {
                SourceSectionState(loading = true, loadedOnce = current.loadedOnce)
            } else {
                current.copy(loadingMore = true, error = null)
            }
            st.copy(sections = st.sections + (source to next))
        }
        viewModelScope.launch {
            val query = snapshot.submittedQuery
            val filters = SourceFilters(
                esjBrowsePath = snapshot.esjPath,
                noveliaSort = snapshot.noveliaSort,
                noveliaType = snapshot.noveliaType,
            )
            val result: CatalogResult = if (query.isBlank()) {
                if (source == SourceId.WENKU8) {
                    CatalogResult(error = SourceError.Unsupported(NOTICE_WENKU8_BROWSE))
                } else {
                    catalog.browse(source, page, filters, hideAdult = snapshot.hideAdult)
                }
            } else {
                catalog.search(source, query, page, filters, hideAdult = snapshot.hideAdult)
            }
            if (generation != token || sourceSeq[source] != seq) return@launch
            applyResult(source, result, reset, query.isBlank())
        }
    }

    private fun applyResult(source: SourceId, result: CatalogResult, reset: Boolean, browseMode: Boolean) {
        _state.update { st ->
            val current = st.section(source)
            val error = result.error
            val next = when {
                error is SourceError.Unsupported && browseMode -> SourceSectionState(
                    notice = error.message,
                    loadedOnce = true,
                )

                error != null && reset -> SourceSectionState(
                    error = friendlyMessage(error),
                    needsVerification = error is SourceError.NeedsVerification,
                    loadedOnce = true,
                )

                error != null -> current.copy(
                    loadingMore = false,
                    error = friendlyMessage(error),
                    loadedOnce = true,
                )

                reset -> SourceSectionState(
                    items = result.items.distinctBy { it.key.canonical },
                    page = result.page,
                    hasMore = result.hasMore,
                    totalPages = result.totalPages,
                    loadedOnce = true,
                )

                else -> current.copy(
                    items = (current.items + result.items).distinctBy { it.key.canonical },
                    page = result.page,
                    hasMore = result.hasMore,
                    totalPages = result.totalPages,
                    loadingMore = false,
                    error = null,
                    loadedOnce = true,
                )
            }
            st.copy(sections = st.sections + (source to next))
        }
    }

    private fun friendlyMessage(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: "加载失败，请稍后重试"

    companion object {
        const val NOTICE_WENKU8_BROWSE = "文库8 暂不支持榜单浏览，输入书名即可搜索。"
        const val ALL_SECTION_LIMIT = 6

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { DiscoverViewModel(container.catalogRepository, container.settingsStore) }
        }
    }
}
