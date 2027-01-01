package com.triread.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.BookDetail
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.model.DownloadState
import com.triread.app.domain.model.ShelfBook
import com.triread.app.domain.repository.BookRepository
import com.triread.app.domain.repository.DownloadManager
import com.triread.app.domain.repository.ShelfRepository
import com.triread.app.domain.source.SourceError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val detail: BookDetail? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: SourceError? = null,
    val warning: String? = null,
    val shelf: ShelfBook? = null,
)

class DetailViewModel(
    private val bookRepository: BookRepository,
    private val shelfRepository: ShelfRepository,
    private val downloadManager: DownloadManager,
    val key: BookKey,
) : ViewModel() {

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    val download: StateFlow<DownloadState?> = downloadManager.observe(key.canonical)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            shelfRepository.observe(key.canonical).collect { book ->
                _state.update { it.copy(shelf = book) }
            }
        }
        load(forceRefresh = false)
    }

    fun refresh() = load(forceRefresh = true)

    private fun load(forceRefresh: Boolean) {
        _state.update {
            it.copy(
                loading = it.detail == null,
                refreshing = forceRefresh || it.detail != null,
                error = if (it.detail == null) null else it.error,
                warning = if (forceRefresh) null else it.warning,
            )
        }
        viewModelScope.launch {
            if (!forceRefresh && _state.value.detail == null) {
                val cached = bookRepository.cachedDetail(key)
                if (cached != null) {
                    _state.update { it.copy(detail = cached, loading = false) }
                }
            }
            try {
                val fresh = bookRepository.detail(key, forceRefresh = forceRefresh)
                _state.update {
                    it.copy(detail = fresh, loading = false, refreshing = false, error = null, warning = null)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val wrapped: SourceError = e as? SourceError ?: SourceError.Remote(-1, e.message ?: "加载失败，请稍后重试")
                com.triread.app.util.AppLog.w("Detail", "详情加载失败 ${key.canonical}：${wrapped.message}", e)
                _state.update { current ->
                    if (current.detail != null) {
                        current.copy(
                            loading = false,
                            refreshing = false,
                            warning = if (forceRefresh) wrapped.message else null,
                            error = null,
                        )
                    } else {
                        current.copy(loading = false, refreshing = false, error = wrapped)
                    }
                }
            }
        }
    }

    fun addToShelf() {
        val detail = _state.value.detail ?: return
        viewModelScope.launch { shelfRepository.add(detail) }
    }

    fun removeFromShelf() {
        viewModelScope.launch { shelfRepository.remove(key.canonical) }
    }

    fun startDownload() {
        val detail = _state.value.detail ?: return
        downloadManager.download(key, detail)
    }

    fun cancelDownload() {
        downloadManager.cancel(key.canonical)
    }

    fun clearDownload() {
        viewModelScope.launch { downloadManager.remove(key) }
    }

    /** Reading a chapter automatically puts the book on the shelf (without a separate tap). */
    fun prepareRead() {
        val detail = _state.value.detail ?: return
        viewModelScope.launch { shelfRepository.add(detail) }
    }

    companion object {
        fun factory(container: AppContainer, key: BookKey): ViewModelProvider.Factory = viewModelFactory {
            initializer { DetailViewModel(container.bookRepository, container.shelfRepository, container.downloadManager, key) }
        }
    }
}
