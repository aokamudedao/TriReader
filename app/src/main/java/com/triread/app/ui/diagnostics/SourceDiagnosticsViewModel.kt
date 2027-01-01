package com.triread.app.ui.diagnostics

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.triread.app.di.AppContainer
import com.triread.app.domain.model.BookSummary
import com.triread.app.domain.model.SourceFilters
import com.triread.app.domain.model.REMOTE_DIAGNOSTIC_SOURCES
import com.triread.app.domain.model.SourceId
import com.triread.app.domain.source.SourceError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StepStatus { OK, FAILED, NEEDS_VERIFICATION }

data class DiagnosticStep(
    val name: String,
    val status: StepStatus,
    val detail: String,
    val elapsedMs: Long,
)

data class SourceDiagnosticReport(
    val source: SourceId,
    val status: StepStatus,
    val steps: List<DiagnosticStep>,
    val finishedAt: Long,
    val totalMs: Long,
)

data class SourceDiagnosticsUiState(
    val running: Set<SourceId> = emptySet(),
    val reports: Map<SourceId, SourceDiagnosticReport> = emptyMap(),
    val cacheStatus: String = "正在检查本地缓存…",
    val cacheReady: Boolean? = null,
)

class SourceDiagnosticsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(SourceDiagnosticsUiState())
    val state: StateFlow<SourceDiagnosticsUiState> = _state.asStateFlow()

    private val runningJobs = mutableMapOf<SourceId, Job>()

    init {
        checkLocalCache()
        runAll()
        viewModelScope.launch {
            container.wenku8Verified.collect { run(SourceId.WENKU8) }
        }
    }

    fun runAll() {
        REMOTE_DIAGNOSTIC_SOURCES.forEach(::run)
    }

    fun run(source: SourceId) {
        if (runningJobs[source]?.isActive == true) return
        runningJobs[source] = viewModelScope.launch {
            _state.update { it.copy(running = it.running + source) }
            val report = diagnose(source)
            _state.update {
                it.copy(
                    running = it.running - source,
                    reports = it.reports + (source to report),
                )
            }
        }
    }

    fun retryWenku8() = run(SourceId.WENKU8)

    private fun checkLocalCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                val dao = container.database.cacheDao()
                val chapters = dao.chapterCount()
                val details = dao.detailCount()
                _state.update {
                    it.copy(
                        cacheStatus = "Room 就绪 · 已缓存 $chapters 章 / $details 部详情 · ${System.currentTimeMillis() - start} ms",
                        cacheReady = true,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Room cache check failed", e)
                _state.update {
                    it.copy(cacheStatus = "Room 初始化失败：${e.javaClass.simpleName}", cacheReady = false)
                }
            }
        }
    }

    private suspend fun diagnose(source: SourceId): SourceDiagnosticReport {
        val startedAt = System.currentTimeMillis()
        val steps = mutableListOf<DiagnosticStep>()
        val bookSource = container.sources[source]

        suspend fun step(name: String, block: suspend () -> String): Boolean {
            val stepStart = System.nanoTime()
            return try {
                val detail = block()
                val elapsed = (System.nanoTime() - stepStart) / 1_000_000L
                steps += DiagnosticStep(name, StepStatus.OK, detail, elapsed)
                Log.i(TAG, "${source.name} [$name] OK ${elapsed}ms: $detail")
                com.triread.app.util.AppLog.i("Diagnostics", "${source.name} [$name] OK ${elapsed}ms: $detail")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourceError) {
                val elapsed = (System.nanoTime() - stepStart) / 1_000_000L
                val status = if (e is SourceError.NeedsVerification) {
                    StepStatus.NEEDS_VERIFICATION
                } else {
                    StepStatus.FAILED
                }
                val detail = e.message ?: e.javaClass.simpleName
                steps += DiagnosticStep(name, status, detail, elapsed)
                Log.w(TAG, "${source.name} [$name] $status ${elapsed}ms: $detail")
                com.triread.app.util.AppLog.w("Diagnostics", "${source.name} [$name] $status ${elapsed}ms: $detail")
                false
            } catch (e: Exception) {
                val elapsed = (System.nanoTime() - stepStart) / 1_000_000L
                val detail = "未预期的错误：${e.javaClass.simpleName}"
                steps += DiagnosticStep(name, StepStatus.FAILED, detail, elapsed)
                Log.e(TAG, "${source.name} [$name] crashed", e)
                com.triread.app.util.AppLog.e("Diagnostics", "${source.name} [$name] 异常", e)
                false
            }
        }

        when (source) {
            SourceId.ESJ -> diagnoseEsj(bookSource, ::step)
            SourceId.WENKU8 -> diagnoseWenku8(bookSource, ::step)
            SourceId.LEGER -> {
                step("韩轻搜索接口连通") {
                    val health = bookSource.checkConnection()
                    if (!health.ok) throw com.triread.app.domain.source.SourceError.Remote(0, health.message)
                    health.message
                }
            }
            SourceId.LOCAL, SourceId.PLUGIN -> Unit
            SourceId.NOVELIA -> {
                container.noveliaBridgeReset()
                diagnoseNovelia(bookSource, ::step)
            }
        }

        val overall = when {
            steps.any { it.status == StepStatus.NEEDS_VERIFICATION } -> StepStatus.NEEDS_VERIFICATION
            steps.any { it.status == StepStatus.FAILED } -> StepStatus.FAILED
            steps.isEmpty() -> StepStatus.FAILED
            else -> StepStatus.OK
        }
        val report = SourceDiagnosticReport(
            source = source,
            status = overall,
            steps = steps.toList(),
            finishedAt = System.currentTimeMillis(),
            totalMs = System.currentTimeMillis() - startedAt,
        )
        Log.i(TAG, "${source.name} finished: ${report.status} in ${report.totalMs}ms (${steps.size} steps)")
        com.triread.app.util.AppLog.i("Diagnostics", "${source.name} 完成：${report.status} · ${report.totalMs}ms · ${steps.size} 步")
        return report
    }

    private suspend fun diagnoseEsj(
        source: com.triread.app.domain.source.BookSource,
        step: suspend (String, suspend () -> String) -> Boolean,
    ) {
        var candidate: BookSummary? = null
        val searchOk = step("搜索「魔法」") {
            val page = source.search("魔法", 0, SourceFilters())
            val safe = page.items.count { !it.isAdult }
            candidate = page.items.firstOrNull { !it.isAdult }
            val filtered = page.items.size - safe
            "返回 ${page.items.size} 条，一般向 $safe 条" + if (filtered > 0) "（已忽略 $filtered 条 R18）" else ""
        }
        if (searchOk && candidate == null) {
            step("浏览轻小说列表") {
                val page = source.browse(0, SourceFilters(esjBrowsePath = "/list/1/"))
                candidate = page.items.firstOrNull { !it.isAdult }
                "返回 ${page.items.size} 条，取首本一般向作品"
            }
        }

        val picked = candidate
        if (picked == null) {
            if (searchOk) {
                // No safe candidate is a valid outcome, but detail/chapter cannot be exercised.
                // Keep the report OK so connectivity is still reported accurately.
                Log.i(TAG, "ESJ: no general-audience candidate for detail probe")
            }
            return
        }

        var firstChapterId: String? = null
        val detailOk = step("详情与目录") {
            val detail = source.detail(picked.key)
            firstChapterId = detail.chapters.firstOrNull()?.id
            "${detail.chapterCount} 章 · ${detail.groups.size} 个分组 · ${detail.tags.size} 个标签"
        }
        if (!detailOk) return
        val chapterId = firstChapterId
        if (chapterId == null) {
            step("首章正文") { throw SourceError.NotFound("目录为空，没有可测试的章节") }
            return
        }
        step("首章正文") {
            val document = source.chapter(picked.key, chapterId)
            "${document.originalTextLength} 字 · ${document.original.size} 个内容块"
        }
    }

    private suspend fun diagnoseWenku8(
        source: com.triread.app.domain.source.BookSource,
        step: suspend (String, suspend () -> String) -> Boolean,
    ) {
        var candidate: BookSummary? = null
        val searchOk = step("搜索「魔法」") {
            val page = source.search("魔法", 0, SourceFilters())
            candidate = page.items.firstOrNull()
            "返回 ${page.items.size} 条 · 第 1 页"
        }
        if (!searchOk) return
        val picked = candidate
        if (picked == null) {
            step("详情与目录") { throw SourceError.NotFound("搜索结果为空，无法继续测试") }
            return
        }

        var firstChapterId: String? = null
        val detailOk = step("详情与目录") {
            val detail = source.detail(picked.key)
            val chapters = detail.chapters
            firstChapterId = (
                chapters.firstOrNull { chapter ->
                    val title = chapter.title
                    "插图" !in title && "插圖" !in title && "彩页" !in title && "彩頁" !in title && "人物" !in title
                } ?: chapters.firstOrNull()
                )?.id
            "${detail.chapterCount} 章 · ${detail.groups.size} 个分卷"
        }
        if (!detailOk) return
        val chapterId = firstChapterId
        if (chapterId == null) {
            step("首章正文") { throw SourceError.NotFound("目录为空，没有可测试的章节") }
            return
        }
        step("首章正文") {
            val document = source.chapter(picked.key, chapterId)
            "${document.originalTextLength} 字 · ${document.original.size} 个内容块"
        }
    }

    private suspend fun diagnoseNovelia(
        source: com.triread.app.domain.source.BookSource,
        step: suspend (String, suspend () -> String) -> Boolean,
    ) {
        var candidate: BookSummary? = null
        val listOk = step("热门列表") {
            val page = source.browse(0, SourceFilters(noveliaSort = 1))
            candidate = page.items.firstOrNull()
            val route = container.noveliaRouteLabel()
            "返回 ${page.items.size} 条 · 共 ${page.totalPages ?: 0} 页 · 线路：$route"
        }
        if (!listOk) return
        val picked = candidate
        if (picked == null) {
            step("详情与目录") { throw SourceError.NotFound("列表为空，无法继续测试") }
            return
        }

        var firstChapterId: String? = null
        val detailOk = step("详情与目录") {
            val detail = source.detail(picked.key)
            firstChapterId = detail.chapters.firstOrNull()?.id
            val engines = detail.availableTranslations.joinToString("/") { it.label }.ifBlank { "无" }
            "${detail.chapterCount} 章 · ${detail.groups.size} 个分组 · 已译引擎 $engines"
        }
        if (!detailOk) return
        val chapterId = firstChapterId
        if (chapterId == null) {
            step("首章正文") { throw SourceError.NotFound("目录为空，没有可测试的章节") }
            return
        }
        step("首章正文") {
            val document = source.chapter(picked.key, chapterId)
            val translations = document.translations.entries
                .filter { it.value.isNotEmpty() }
                .joinToString("/") { it.key.label }
                .ifBlank { "无译文" }
            "原文 ${document.originalTextLength} 字 / ${document.original.size} 块 · 译文 $translations"
        }
    }

    companion object {
        private const val TAG = "SourceDiagnostics"

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { SourceDiagnosticsViewModel(container) }
        }
    }
}
