package com.triread.app.data.plugin

import android.content.Context
import com.triread.app.util.AppLog
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PluginRecord(
    val manifest: PluginManifest,
    val enabled: Boolean,
)

/** 插件生命周期管理：负责本地脚本文件存储、导入校验、启用开关、卸载与执行器获取。 */
class PluginManager(
    context: Context,
    private val bridge: PluginBridge = DefaultPluginBridge(),
) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "plugins").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences("trireader_plugins", Context.MODE_PRIVATE)

    private val _plugins = MutableStateFlow<List<PluginRecord>>(emptyList())
    val plugins: StateFlow<List<PluginRecord>> = _plugins.asStateFlow()

    private val runnerCache = HashMap<String, Pair<Long, JsPluginRunner>>()

    init {
        reload()
    }

    private fun fileFor(id: String): File = File(dir, "$id.js")

    fun reload() {
        val list = mutableListOf<PluginRecord>()
        dir.listFiles { f -> f.isFile && f.extension == "js" }?.sortedBy { it.name }?.forEach { file ->
            runCatching {
                val manifest = JsPluginRunner.parseManifest(file.readText(Charsets.UTF_8), bridge)
                // 文件重命名/元数据 id 与文件名不一致时以元数据 id 为准
                val enabled = prefs.getBoolean("enabled_${manifest.id}", true)
                list.add(PluginRecord(manifest, enabled))
            }.onFailure {
                AppLog.w("Plugin", "跳过无法解析的插件文件 ${file.name}: ${it.message}")
            }
        }
        _plugins.value = list
    }

    /** 校验并安装插件源码，返回元数据；校验失败抛 IllegalArgumentException，绝不写入损坏文件。 */
    fun installFromScript(script: String): PluginManifest {
        val manifest = JsPluginRunner.parseManifest(script, bridge)
        val file = fileFor(manifest.id)
        val isNew = !file.exists()
        file.writeText(script, Charsets.UTF_8)
        runnerCache.remove(manifest.id)
        if (isNew) prefs.edit().putBoolean("enabled_${manifest.id}", true).apply()
        reload()
        AppLog.i("Plugin", "插件已安装：${manifest.name} (${manifest.id}) v${manifest.version}")
        return manifest
    }

    fun installFromAsset(assetName: String): PluginManifest {
        val text = appContext.assets.open("plugins/$assetName").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return installFromScript(text)
    }

    fun setEnabled(pluginId: String, enabled: Boolean) {
        prefs.edit().putBoolean("enabled_$pluginId", enabled).apply()
        reload()
    }

    fun uninstall(pluginId: String) {
        runnerCache.remove(pluginId)
        fileFor(pluginId).delete()
        prefs.edit().remove("enabled_$pluginId").apply()
        reload()
    }

    fun readScript(pluginId: String): String? = fileFor(pluginId).takeIf { it.exists() }?.readText(Charsets.UTF_8)

    fun enabledRecords(): List<PluginRecord> = _plugins.value.filter { it.enabled }

    fun findRecord(pluginId: String): PluginRecord? = _plugins.value.firstOrNull { it.manifest.id == pluginId }

    fun getRunner(pluginId: String): JsPluginRunner {
        val file = fileFor(pluginId)
        if (!file.exists()) throw com.triread.app.domain.source.SourceError.Unsupported("插件 $pluginId 未安装")
        if (!prefs.getBoolean("enabled_$pluginId", true)) {
            throw com.triread.app.domain.source.SourceError.Unsupported("插件 $pluginId 已停用")
        }
        val stamp = file.lastModified()
        val cached = runnerCache[pluginId]
        if (cached != null && cached.first == stamp) return cached.second
        val runner = JsPluginRunner(file.readText(Charsets.UTF_8), bridge)
        runnerCache[pluginId] = stamp to runner
        return runner
    }
}
