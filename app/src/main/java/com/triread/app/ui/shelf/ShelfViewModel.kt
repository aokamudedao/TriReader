package com.triread.app.ui.shelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.ShelfBook
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.repository.ShelfRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ShelfViewMode { GRID, LIST, SPINE }

data class ShelfUiState(
    val filter: SourceId? = null,
    val viewMode: ShelfViewMode = ShelfViewMode.SPINE,
    val searchActive: Boolean = false,
    val query: String = "",
    val importing: Boolean = false,
    val importMessage: String? = null,
)

class ShelfViewModel(
    private val repository: ShelfRepository,
    private val localImporter: com.triread.app.data.local.LocalBookImporter? = null,
) : ViewModel() {

    private val _booksReady = MutableStateFlow(false)
    val booksReady: StateFlow<Boolean> = _booksReady.asStateFlow()

    val books: StateFlow<List<ShelfBook>> = repository.books
        .onEach { _booksReady.value = true }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _ui = MutableStateFlow(ShelfUiState())
    val ui: StateFlow<ShelfUiState> = _ui.asStateFlow()

    fun setFilter(source: SourceId?) {
        _ui.value = _ui.value.copy(filter = source)
    }

    fun setViewMode(mode: ShelfViewMode) {
        if (_ui.value.viewMode != mode) _ui.value = _ui.value.copy(viewMode = mode)
    }

    fun toggleSearch() {
        val active = !_ui.value.searchActive
        _ui.value = _ui.value.copy(searchActive = active, query = if (active) _ui.value.query else "")
    }

    fun setQuery(query: String) {
        _ui.value = _ui.value.copy(query = query)
    }

    fun remove(canonical: String) {
        viewModelScope.launch { repository.remove(canonical) }
    }


    fun importLocalFiles(uris: List<android.net.Uri>) {
        val importer = localImporter ?: return
        if (uris.isEmpty() || _ui.value.importing) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(importing = true, importMessage = "准备导入 ${uris.size} 个文件…")
            var success = 0
            var failed = 0
            var firstError: String? = null
            uris.forEachIndexed { index, uri ->
                _ui.value = _ui.value.copy(importMessage = "正在导入 (${index + 1}/${uris.size})：解析章节与封面…")
                runCatching { importer.importFromUri(uri) }
                    .onSuccess { summary ->
                        runCatching { repository.addSummary(summary) }
                        success++
                    }
                    .onFailure { e ->
                        failed++
                        if (firstError == null) firstError = e.message
                    }
            }
            val summaryText = buildString {
                append("导入完成：成功 ").append(success).append(" 本")
                if (failed > 0) append("，失败 ").append(failed).append(" 本").append(firstError?.let { "（$it）" } ?: "")
            }
            _ui.value = _ui.value.copy(
                importing = false,
                importMessage = summaryText,
                filter = if (success > 0) null else _ui.value.filter,
            )
        }
    }

    fun dismissImportMessage() {
        if (!_ui.value.importing) _ui.value = _ui.value.copy(importMessage = null)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { ShelfViewModel(container.shelfRepository, container.localBookImporter) }
        }
    }
}
