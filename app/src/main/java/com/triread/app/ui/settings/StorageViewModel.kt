package com.triread.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.BookKey
import com.triread.app.domain.repository.StorageRepository
import com.triread.app.domain.repository.StorageStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class StorageUiState(
    val loading: Boolean = true,
    val stats: StorageStats = StorageStats(),
)

class StorageViewModel(
    private val storageRepository: StorageRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(StorageUiState())
    val state: StateFlow<StorageUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    private var lastRefreshAt: Long = 0L

    /** 主标签切换常驻后避免每次可见都全表 SUM 扫描数据库；超过 15 秒才自动刷新。 */
    fun refreshIfStale() {
        val now = System.currentTimeMillis()
        if (!_state.value.loading && now - lastRefreshAt < 15_000L) return
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val stats = storageRepository.stats()
            lastRefreshAt = System.currentTimeMillis()
            _state.value = StorageUiState(loading = false, stats = stats)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            storageRepository.clearCache()
            refresh()
        }
    }

    fun removeDownload(key: BookKey) {
        viewModelScope.launch {
            storageRepository.removeDownload(key)
            refresh()
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { StorageViewModel(container.storageRepository) }
        }
    }
}
