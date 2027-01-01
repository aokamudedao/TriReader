# 三源阅读器 · App 设计方案

> 工作名：**TriReader（三页）**，包名默认 `com.triread.app`（可改）  
> 平台：Android 原生（Kotlin + Jetpack Compose）  
> 输入：ESJ Zone、Wenku8、绿站 Novelia 三个公开书源  
> 配套文档：[接口调研](./interface-research.md)

---

## 1. 产品定位

一个**本地优先、三源聚合**的轻小说阅读 App：

- **一个搜索框**：同时搜 ESJ、Wenku8、绿站，按来源分区展示，单源失败不影响其他源。
- **一个书架**：三源作品混排，不绑定账号，进度、缓存、设置全部存本机。
- **一个阅读器**：统一的目录、排版、主题、进度与离线缓存；绿站额外支持中文译文 / 原文 / 双语切换。
- **不碰权限边界**：只读公开页面；不破解验证码、不绕过登录/付费/权限章节；Wenku8 的 Cloudflare 验证由用户在 WebView 中本人完成。

### 1.1 首版范围（MVP）

| 做 | 不做（放到后续） |
|---|---|
| 三源搜索、浏览、详情、目录、正文 | 账号登录、评论、论坛、社区 |
| 本地书架、阅读进度、继续阅读 | 云同步 / WebDAV / 多设备 |
| 滚动阅读、主题、字号行距、章节目录 | 仿真翻页、卷轴动画、TTS 朗读 |
| 章节内存缓存 + 最近章节持久缓存 | 整本下载、EPUB 导出、本地导入 |
| 绿站译文切换（Sakura / GPT / 有道 / 原文 / 双语） | 绿站文库小说（需下载 EPUB 再解析） |
| 默认隐藏 R18；Wenku8 WebView 验证 | 绕过付费/权限章节、自动过验证码 |

### 1.2 目标用户与使用场景

- 在通勤/睡前用手机追更，希望三个站的书在一个书架里续读。
- 对绿站的机翻版本有选择需求（Sakura / GPT / 有道），需要原文对照。
- 接受首次使用 Wenku8 时做一次人机验证。

---

## 2. 技术选型

| 层 | 选择 | 理由 |
|---|---|---|
| 语言 / UI | Kotlin 2.x + Jetpack Compose + Material 3 | 原生体验、状态驱动、与参考项目同路线；生态成熟 |
| 构建 | Gradle Kotlin DSL + Version Catalog；JDK 17；compileSdk/targetSdk 36；minSdk 26 | 与 Novelia 工具链要求一致；Android 8.0+ 覆盖率足够 |
| 网络 | OkHttp 4 + kotlinx.serialization | JSON（绿站）与 HTML（ESJ/Wenku8）共用连接池、Cookie、超时、拦截器 |
| HTML 解析 | Jsoup | 选择器清晰、容错好；解析结果统一映射为领域模型 |
| 图片 | Coil 3（OkHttp 引擎） | 磁盘/内存缓存；可按源加 Referer 请求头；加载失败显示排版封面 |
| 本地存储 | Room + DataStore Preferences | 书架、进度、章节缓存结构化；设置用 DataStore |
| 依赖注入 | 手写 `AppContainer` | 首版单模块，避免 Hilt/KSP 的构建复杂度；测试可替换 |
| 导航 | Navigation Compose | 页面少，类型安全路由足够 |
| 后台任务 | WorkManager（M3 起） | 预缓存/离线下载；MVP 不需要 |
| 验证 | JUnit + MockWebServer + 解析夹具 | 三源解析器可离线回归；真机联调放手动诊断页 |

### 为什么首版不用 Rust

你准备安装 Rust/Cargo，但首版**不需要**：

- 网络、HTML 解析、JSON、Room、Compose 全部用 Kotlin 已足够，且 Jsoup/OkHttp 更省事。
- 引入 Rust 需要 JNI/UniFFI、NDK、交叉编译，且 **WebView Cookie 与 OkHttp/Wenku8 验证流程的互通在 Kotlin 层最简单**。
- 如果以后要做桌面版共用核心、自研 EPUB 排版或复杂文本处理，再抽 Rust 共享库不迟。

结论：**JDK 17 + Android SDK 36 + Gradle Wrapper 即可开始**，Rust 工具链可以暂缓。

### 为什么用原生 Android 而不是 Web 套壳

- 原生 WebView + OkHttp 的 Cookie 转交可控，Wenku8 验证体验最好。
- 长列表阅读性能、字体排版、系统返回手势、深色模式、离线缓存都更稳。
- 不引入跨平台运行时体积与构建链。

---

## 3. 总体架构

```text
┌──────────────────────────── Compose UI ────────────────────────────┐
│  ShelfScreen   DiscoverScreen   DetailScreen   ReaderScreen        │
│  SettingsScreen   Wenku8VerifyScreen   SourceDiagnosticsScreen     │
└───────────────────────────────┬────────────────────────────────────┘
                                │ StateFlow / UiState
┌───────────────────────────────▼────────────────────────────────────┐
│                 ViewModels（AndroidX ViewModel + 协程）              │
│  ShelfViewModel  DiscoverViewModel  DetailViewModel  ReaderViewModel│
└───────────────────────────────┬────────────────────────────────────┘
                                │ suspend / Flow
┌───────────────────────────────▼────────────────────────────────────┐
│                    Repository 层（唯一业务入口）                      │
│  LibraryRepository  BookRepository  ChapterRepository              │
│  SearchRepository   SettingsRepository  CacheManager               │
└───────────────┬───────────────────────────────┬────────────────────┘
                │                               │
┌───────────────▼──────────────┐   ┌────────────▼────────────────────┐
│  BookSource 适配层            │   │  本地数据                        │
│  EsjSource    (Jsoup)        │   │  Room: shelf/progress/          │
│  Wenku8Source (Jsoup+GBK)    │   │        detail/chapter cache     │
│  NoveliaSource(JSON)         │   │  DataStore: reader settings     │
│  SourceRegistry / RateLimiter│   │  OKHttp Cache / Coil DiskCache  │
└───────────────┬──────────────┘   └─────────────────────────────────┘
                │
┌───────────────▼────────────────────────────────────────────────────┐
│  网络基础设施：HttpClientFactory / CookieJar / 拦截器 / 错误映射       │
│  ESJ 直连   Wenku8（WebView 验证后复用 Cookie）   Novelia API        │
└────────────────────────────────────────────────────────────────────┘
```

原则：

1. **UI 不接触 HTML/JSON**：所有源差异在 `BookSource` 适配层消化成统一模型。
2. **Repository 是唯一入口**：缓存、限流、去重、错误映射都在 Repository/Source 内完成，ViewModel 只管状态。
3. **单模块、按包分层**：首版不拆多模块，避免 Gradle 配置成本；包边界清晰，未来可平移为 `:core:*` / `:source:*`。
4. **手动 DI**：`AppContainer` 在 `Application` 中创建，ViewModel 用 `viewModelFactory` 注入；测试可构造假 Source。

---

## 4. 工程与包结构

```text
app/src/main/java/com/triread/app/
├─ TriReaderApp.kt / MainActivity.kt
├─ di/AppContainer.kt
├─ domain/
│  ├─ model/        BookKey, SourceId, BookSummary, BookDetail,
│  │                ChapterGroup, ChapterRef, ChapterDocument, Block, ...
│  ├─ source/       BookSource, SourceCapabilities, SourceFilters,
│  │                SourceError, SourceHealth
│  └─ repository/   LibraryRepository, BookRepository, ChapterRepository,
│                   SearchRepository, SettingsRepository, CacheManager
├─ data/
│  ├─ source/
│  │  ├─ esj/       EsjSource.kt, EsjParser.kt
│  │  ├─ wenku8/    Wenku8Source.kt, Wenku8Parser.kt, Wenku8Session.kt
│  │  └─ novelia/   NoveliaSource.kt, NoveliaApi.kt, NoveliaDto.kt
│  ├─ network/      HttpClientFactory.kt, SourceInterceptors.kt,
│  │                RateLimiter.kt, ErrorMapper.kt, UserAgents.kt
│  └─ local/        AppDatabase.kt, entities/, daos/, SettingsDataStore.kt
└─ ui/
   ├─ theme/        Color.kt, Type.kt, Theme.kt, ReaderThemes.kt
   ├─ navigation/   TriReaderNavHost.kt, Routes.kt
   ├─ components/   BookCover.kt, SourceBadge.kt, LoadingState.kt, ErrorCard.kt
   ├─ shelf/        ShelfScreen.kt, ShelfViewModel.kt
   ├─ discover/     DiscoverScreen.kt, DiscoverViewModel.kt, FilterSheet.kt
   ├─ detail/       DetailScreen.kt, DetailViewModel.kt
   ├─ reader/       ReaderScreen.kt, ReaderViewModel.kt, ReaderSettingsSheet.kt
   ├─ settings/     SettingsScreen.kt, SettingsViewModel.kt, SourceDiagnosticsScreen.kt
   └─ verify/       Wenku8VerifyScreen.kt
```

测试目录：

```text
app/src/test/java/com/triread/app/
├─ data/source/esj/EsjParserTest.kt
├─ data/source/wenku8/Wenku8ParserTest.kt
├─ data/source/novelia/NoveliaApiTest.kt
└─ repository/ChapterRepositoryTest.kt
app/src/test/resources/fixtures/
├─ esj/list.html, esj/tag.html, esj/detail.html, esj/chapter.html
├─ wenku8/search.html, wenku8/book.html, wenku8/toc.html, wenku8/chapter.html
└─ novelia/novel_list.json, novel_detail.json, chapter.json
```

---

## 5. 统一领域模型

```kotlin
enum class SourceId { ESJ, WENKU8, NOVELIA }

// 稳定身份：esj:1788983302 / wenku8:1508 / novelia:syosetu/n1234ab
data class BookKey(
    val source: SourceId,
    val bookId: String,          // ESJ detailId / Wenku8 bookId / Novelia novelId
    val provider: String? = null // 仅 Novelia 使用
) {
    val canonical: String get() = when (source) {
        SourceId.ESJ -> "esj:$bookId"
        SourceId.WENKU8 -> "wenku8:$bookId"
        SourceId.NOVELIA -> "novelia:$provider/$bookId"
    }
}

data class BookSummary(
    val key: BookKey,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val tags: List<String> = emptyList(),
    val chapterCount: Int? = null,
    val wordCount: Long? = null,
    val translatedCount: Int? = null,
    val updatedAt: Long? = null,
    val isAdult: Boolean = false,
    val statusText: String? = null,
    val sourceExtra: Map<String, String> = emptyMap()
)

data class BookDetail(
    val key: BookKey,
    val title: String,
    val author: String = "",
    val coverUrl: String? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val stats: BookStats = BookStats(),
    val groups: List<ChapterGroup> = emptyList(),
    val sourceUrl: String,
    val isAdult: Boolean = false,
    val availableTranslations: List<TranslationEngine> = emptyList()
) {
    val chapters: List<ChapterRef> get() = groups.flatMap { it.chapters }
}

data class ChapterGroup(val title: String? = null, val chapters: List<ChapterRef>)

data class ChapterRef(
    val id: String,
    val title: String,
    val index: Int,          // 全书可读章节序号，0 起
    val groupIndex: Int = 0
)

sealed interface Block {
    data class Text(val text: String) : Block
    data class Image(val url: String, val headers: Map<String, String> = emptyMap()) : Block
}

enum class TranslationEngine(val label: String) {
    SAKURA("Sakura"), GPT("GPT"), YOUDAO("有道")
}

// ESJ / Wenku8：original 即中文正文，translations 为空
// Novelia：original 为原文，translations 为可用译文
data class ChapterDocument(
    val key: BookKey,
    val chapterId: String,
    val title: String,
    val original: List<Block>,
    val translations: Map<TranslationEngine, List<Block>> = emptyMap(),
    val prevId: String? = null,
    val nextId: String? = null
) {
    val hasTranslation: Boolean get() = translations.isNotEmpty()
    val defaultEngine: TranslationEngine?
        get() = listOf(TranslationEngine.SAKURA, TranslationEngine.GPT, TranslationEngine.YOUDAO)
            .firstOrNull { translations[it].orEmpty().isNotEmpty() }
}

data class ReadingProgress(
    val key: BookKey,
    val chapterId: String,
    val chapterIndex: Int,
    val paragraphIndex: Int = 0,
    val chapterProgress: Float = 0f, // 0..1，用于书架展示
    val updatedAt: Long
)
```

源适配接口：

```kotlin
data class SourceFilters(
    val wenku8Category: Wenku8Category = Wenku8Category.ALL,
    val noveliaProviders: Set<String> = NOVELIA_ALL_PROVIDERS,
    val noveliaType: Int = 0,      // 0 全部 / 1 连载 / 2 完结 / 3 短篇
    val noveliaSort: Int = 0,      // 0 更新 / 1 点击 / 2 相关
    val noveliaTranslate: Int = 0  // 0 全部 / 1 GPT / 2 Sakura
)

data class SourcePage(
    val items: List<BookSummary>,
    val page: Int,
    val hasMore: Boolean,
    val totalPages: Int? = null
)

interface BookSource {
    val id: SourceId
    val capabilities: SourceCapabilities
    suspend fun browse(page: Int, filters: SourceFilters): SourcePage
    suspend fun search(query: String, page: Int, filters: SourceFilters): SourcePage
    suspend fun detail(key: BookKey): BookDetail   // 含目录
    suspend fun chapter(key: BookKey, chapterId: String): ChapterDocument
    suspend fun checkConnection(): SourceHealth
}

sealed class SourceError(message: String?) : Exception(message) {
    data class Network(val cause: Throwable? = null) : SourceError("网络连接失败")
    data class NeedsVerification(val source: SourceId) : SourceError("需要在浏览器中完成人机验证")
    data class NotFound(val reason: String? = null) : SourceError(reason ?: "内容不存在或已下架")
    data class PermissionDenied(val reason: String? = null) : SourceError(reason ?: "需要原站登录或更高权限")
    data class RateLimited(val retryAfterSeconds: Long? = null) : SourceError("请求过于频繁，请稍后再试")
    data class ParseFailed(val source: SourceId) : SourceError("页面结构可能已变化")
    data class Unsupported(val feature: String) : SourceError("当前书源不支持该功能")
    data class Remote(val code: Int, val detail: String? = null) : SourceError(detail ?: "书源服务暂时不可用")
}
```

---

## 6. 三源适配策略

### 6.1 ESJ

| 能力 | 实现 |
|---|---|
| 浏览 | `/list/1/`（轻小说）、`/list-21/`（原创），取首屏 40 条 |
| 搜索 | `/tags/{关键词}/`，按标签/关键词页解析 40 条；UI 提示“按标签检索” |
| 详情 | `/detail/{id}.html` → 简介、标签、统计、分组目录；返回论坛落地页判为 `NotFound` |
| 章节 | `/forum/{bookId}/{chapterId}.html` → `.forum-content` 转 `Block` |
| 上一/下一章 | 由 `BookDetail.chapters` 的线性顺序计算，不依赖页面按钮 |
| 限速 | 1 并发，≥ 800 ms 间隔 |
| 特殊处理 | 章节 URL 的旧域名替换为配置基址；封面 `data-src` 兜底；`18+` 卡片默认隐藏 |

### 6.2 Wenku8

| 能力 | 实现 |
|---|---|
| 搜索 | `GET /modules/article/search.php?searchtype=articlename&searchkey={GBK编码}&page={n}`；处理 302 单结果直达 |
| 浏览 | MVP：仅搜索（或提供“最近更新/总点击”榜单，失败不影响搜索）；P1 |
| 详情 | `/book/{id}.htm`，GBK 解码；提取书名、作者、封面、简介、元信息、目录链接 |
| 目录 | 请求详情页里的“小说目录”链接；`td.vcss` 为卷、`td.ccss a` 为章，解析相对 URL |
| 正文 | 请求目录中的完整章节 URL；`#title`、`#content` 清洗广告尾巴 |
| 图片 | 图片块带 `Referer: https://www.wenku8.net/` 与 Cookie；Coil 经同一 OkHttp 客户端加载 |
| 验证 | 遇到 Cloudflare 挑战 → `NeedsVerification` → 引导 WebView 验证 → 同步 Cookie 后重试一次 |
| 限速 | 1 并发，≥ 1200 ms 间隔；批量缓存串行 + 退避 |

**Wenku8 会话管理（`Wenku8Session`）**

```text
请求 → 命中 NeedsVerification?
        ├─ 否 → 正常解析
        └─ 是 → UI 打开 Wenku8VerifyScreen
                 → WebView 加载 https://www.wenku8.net/（固定 UA）
                 → 用户本人完成验证/可选登录
                 → 页面稳定后 CookieManager.getCookie(url)
                 → 解析为 OkHttp Cookie → 放入内存 CookieJar（并 flush WebView）
                 → 自动重试原请求一次
```

- OkHttp 与 WebView 使用同一个 `UserAgents.WENKU8` 常量。
- 只对 `www.wenku8.net` 与其挑战域名放行；WebView 禁用文件访问、无 JS Bridge。
- 不持久化 Cookie 到我们自己的数据库；WebView 自身 Cookie 由系统管理，冷启动可先尝试从中恢复 Cookie 到内存 Jar。
- 验证失败/过期：给出“重新验证 / 打开原站 / 暂时只看其他源”三个选项。

### 6.3 Novelia（绿站）

| 能力 | 实现 |
|---|---|
| 搜索/浏览 | `GET /api/novel`：`page`（0 起）、`pageSize=20`、`query`、`provider`、`type`、`level=1`、`translate`、`sort` |
| 详情/目录 | `GET /api/novel/{provider}/{novelId}`；`chapterId==null` 的 toc 项转分组标题 |
| 章节 | `GET /api/novel/{provider}/{novelId}/chapter/{chapterId}`；`<图片>` 前缀转图片块 |
| 译文 | 缓存完整原文 + Sakura/GPT/有道数组；阅读器本地切换 译文/原文/双语，不重复请求 |
| 封面 | API 不返回封面 → 用书名首字 + 来源色生成排版封面 |
| 文库小说 | 首版不接；P2 下载 EPUB 后本地解析 |
| 限速 | 2 并发以内，≥ 300 ms 间隔；列表/详情内存缓存 5 分钟 |
| 线路 | API 基址可配置（默认 `https://n.novelia.cc/api/`），设置页提供“测试连接” |

**Novelia 译文选版规则**

```text
可用译文 = { Sakura: sakuraParagraphs, GPT: gptParagraphs, 有道: youdaoParagraphs } 中非空项
默认译文 = Sakura ?: GPT ?: 有道 ?: 原文
原文模式 = paragraphs
双语模式 = paragraphs[i] 与 当前译文[i] 逐段配对；长度不齐时较长者补齐
```

阅读器只在 `hasTranslation == true` 时显示“译文 / 原文 / 双语”切换；ESJ/Wenku8 不显示该控件。

---

## 7. 数据与缓存设计

### 7.1 Room 表

| 表 | 主键 | 内容 |
|---|---|---|
| `shelf_books` | `book_key` | 加入时间、置顶、`summary_json`（BookSummary 序列化）、最近阅读时间 |
| `reading_progress` | `book_key` | `chapter_id`、`chapter_index`、`paragraph_index`、`chapter_progress`、`updated_at`、`book_title`、`chapter_title` |
| `cached_details` | `book_key` | `detail_json`、`fetched_at` |
| `cached_chapters` | `book_key + chapter_id` | `chapter_json`、`fetched_at`、`size_bytes` |
| `bookmarks`（P2） | 自增 ID | 书、章、段落、摘录、时间 |

- 详情缓存 TTL：30 分钟；列表不持久化（内存复用 + 下拉刷新）。
- 章节缓存：最近读过的章节长期保留，LRU 上限默认 200 章或 50 MB（设置页可清理）；当前正在读的章节与下一章始终优先。
- 书架卡片优先用 `shelf_books.summary_json` + `reading_progress` 渲染，不依赖网络；进入详情后再刷新元数据并回写摘要。
- 进度写入：阅读时每 2 秒或离开页面/切章时写入，使用 `Flow` 合并，避免频繁写库。

### 7.2 设置（DataStore）

- 阅读：主题（纸白/羊皮/护眼绿/夜间/纯黑）、字号、行距、段距、页边距、首行缩进、字体（系统默认/衬线）、绿站默认视图（译文/原文/双语）与译文优先级。
- 内容：默认隐藏 R18（默认开）；恢复默认。
- 书源：Wenku8 验证入口与状态；高级：Novelia API 基址（默认值不可删空）。
- 存储：章节缓存占用、清理；搜索历史清理。

---

## 8. 页面与交互设计

### 8.1 信息架构（底部导航 3 项）

```text
[书架]      [发现]      [我的]
  │           │           └─ 阅读设置 / 内容过滤 / 书源与验证 / 存储 / 关于
  ├─ 继续阅读卡片
  ├─ 来源筛选：全部 / ESJ / 文库8 / 绿站
  └─ 书架列表（封面、书名、来源角标、进度）
```

### 8.2 书架 Shelf

- 顶部：标题「书架」+ 搜索图标（本地过滤书名/作者）+ 更多（排序：最近阅读/加入时间/书名）。
- 继续阅读卡：显示最近阅读的一本：封面、书名、章节名、“继续阅读”按钮；无进度时引导去发现页。
- 来源筛选 Chips：全部 / ESJ / 文库8 / 绿站；每本书封面角标显示来源短标（ESJ / 文库8 / 绿站），配不同颜色但**同时带文字**，不只靠颜色区分。
- 网格 3 列（手机竖屏 3 列，宽屏自适应 4–6 列）；长按或点“更多”菜单：查看详情、从书架移除（不删除缓存时二次确认）、清除本书缓存。
- 空状态：插画/排版图形 + “去发现页找书”按钮。
- 下拉刷新：批量刷新已缓存详情的书架书（限速、逐本，失败跳过并提示）。

### 8.3 发现 Discover

顶部搜索框（占位：`搜索书名、作者或标签`，输入法搜索键触发，不实时请求），下方来源 Tab：`全部 | ESJ | 文库8 | 绿站`。

**全部**：
- 提交搜索后并行请求三个源（各自独立超时/异常），按来源分区显示前 5–10 条；每区右上角“查看全部”切到对应单源 Tab。
- 某源失败：在该分区显示紧凑错误卡（如“文库8 需要完成验证”+按钮），其他源照常显示。
- 空查询：显示三源推荐区（绿站按点击 sort=1、ESJ 最新列表、文库8 榜单若启用），懒加载。

**单源 Tab**：
- 顶部筛选栏（按源不同）：
  - ESJ：分类（轻小说 `/list/1/` / 原创 `/list-21/`）；搜索只走标签页，UI 注明“按标签检索”。
  - 文库8：仅搜索；占位文案“输入书名搜索文库8”。
  - 绿站：筛选按钮打开底部面板：原始来源多选（成为小说家吧 / Kakuyomu / Pixiv / Hameln / Novelup / Alphapolis）、状态（全部/连载/完结/短篇）、排序（更新/点击/相关）、已有译文（全部/GPT/Sakura）。
- 结果列表项：封面（或排版封面）、书名（绿站优先中文）、作者、标签（最多 3 个）、来源/状态、字数或章节数、译文章数（绿站）；点击进详情。
- 分页：首屏加载下一页；底部“加载更多”按钮或滚动触发。绿站用 `page=0` 起，ESJ 无分页，文库8 用 `page=1` 起。
- 搜索历史：最近 10 条，本地 DataStore；点击回填并搜索。

**过滤策略**：默认 `hideAdult=true`；ESJ 卡片带 `18+` 直接过滤；绿站固定 `level=1`；设置里关闭隐藏需二次确认，但绿站匿名 API 仍只取一般向。

### 8.4 详情 Detail

- 顶部大封面模糊背景（可选）或纯色主题背景；封面 + 书名 + 作者 + 来源角标；R18 标签不展示给已隐藏用户。
- 操作区：主按钮「加入书架 / 已在书架」+ 「开始阅读 / 继续阅读」（读过的书优先显示续读）；次按钮「打开原站」。
- 信息区：简介（默认 4 行，可展开）、标签、统计（章节数/字数/浏览/收藏，有则显示）、译文进度（绿站：Sakura/GPT/有道 已译章数）。
- 目录区：章节搜索框（本地筛选目录）；分组可折叠；显示“已缓存”小图标；点击章节直接进入阅读并更新进度（若书未在书架，自动加入书架）。
- 加载：先用书架摘要渲染顶部骨架，再拉详情；失败展示错误卡与重试，不白屏。
- 绿站：显示“已译 x / total 章”。

### 8.5 阅读器 Reader（核心）

**布局**：全屏沉浸式；点击屏幕中部切换顶/底栏。

- 顶栏：返回、书名（单行省略）、章节名（副标题）；右侧：更多（打开原站、缓存本章、刷新本章）。
- 正文：`LazyColumn`；填充色为阅读主题背景；文本块按主题排版（默认首行缩进 2 字符、段间距 0.6em、行距 1.7）；图片块全宽圆角、可点开大图（P2）。
- 章末卡片：“下一章：{标题}”按钮；末章显示“已读完，返回目录”。
- 底栏：进度条 + 百分比（本章或全书，设置可切换）；按钮：上一章、目录、下一章、排版（Aa）。
- 排版面板（底部 Sheet）：主题 5 选、字号滑块（12–32sp）、行距、段距、页边距、首行缩进开关、绿站视图（译文/原文/双语）与译文引擎下拉。
- 目录抽屉：从左侧滑出；高亮当前章、自动滚到当前章；分组折叠；顶部有正倒序切换与搜索图标。

**状态与恢复**

- 进入时 `ReaderViewModel` 解析 `bookKey + chapterId`；优先读 Room 缓存，无缓存再请求；如果请求失败但有旧缓存，显示旧缓存 + “离线内容”提示。
- 记录 `chapterId`、`paragraphIndex`（首个可见 item 的索引）、`chapterProgress`；`DisposableEffect` 在离开时强制保存。
- 换章：更新进度为新章 index 0；下一章 ID 由当前 `BookDetail.chapters` 的线性顺序计算，绿站若 `nextId` 与目录不一致以目录为准。
- 预取：当前章节加载成功、滚动超过 60% 时后台预取下一章（不阻塞 UI，失败静默）。
- 进程被杀后重进：书架“继续阅读”按 `reading_progress` 恢复章节和段落位置。

**绿站译文切换**

- 切换不重新请求：Repository 返回的 `ChapterDocument` 同时含原文和所有可用译文数组。
- 段落对齐以原文段落为基准；双语模式每个 item 渲染原文 + 译文两段（译文用强调色/细左边线区分）；图片段落在双语下只渲染一次。
- 若所选章节无任何译文，默认显示原文并提示“本章暂无译文”，译文切换置灰。

**排版与主题**

- 主题：纸白、羊皮、护眼绿、夜间、纯黑（具体色值在实现时统一定义在 `ReaderThemes.kt`，正文与工具栏共用同一套 token）。
- 全局默认 + 单书覆盖（P2）；首版只做全局设置，进入阅读器即时生效。
- 系统字号放大不破坏布局：阅读器字号由自身滑块控制，UI 其余部分遵循系统字体缩放。

### 8.6 我的 / 设置

- 阅读偏好（跳转到阅读设置页）。
- 内容与过滤：隐藏 R18（默认开，关闭需确认）；数据来源与版权说明。
- 书源与验证：
  - 三个源的状态卡（正常 / 需要验证 / 不可用 / 未测试）+ “测试连接”按钮（分别发一个轻量请求，结果就地显示）。
  - Wenku8：“去验证 / 重新验证”按钮、当前验证状态。
  - 高级：Novelia API 基址（只读展示默认值 + 可编辑，恢复默认）。
- 存储：章节缓存数量/占用、清理章节缓存、清理全部本地数据（二次确认，保留阅读设置或全部清除可选）。
- 关于：版本、开源许可、免责声明（内容来自第三方站点，本应用不存储与分发内容，仅个人阅读用途）。

### 8.7 Wenku8 验证页

- 顶部说明 + 状态文本（“正在加载 / 请完成人机验证 / 验证成功，正在返回…”）。
- 中间 WebView（约屏幕 65% 高度）加载 `https://www.wenku8.net/`；提供“重新加载”“取消”按钮。
- 成功判定：`onPageFinished` 后 title 不含 `Just a moment` / `请稍候` / `安全验证`，且 URL host 为 `www.wenku8.net` 且不在 `__cf_chl` 挑战路径；延迟 1.5 秒再次确认后读取 Cookie。
- 结果通过 `SavedStateHandle.previousBackStackEntry` 或共享 `Wenku8Session` 的 `StateFlow` 回传；Discover/Detail 页面监听成功事件后自动重试挂起的请求。
- 若用户手动进入原站并在 WebView 中登录，App 只读公开章节与账号本来可见的章节，不做权限提升。

---

## 9. 网络层设计

### 9.1 客户端

- 三个源各一个 `OkHttpClient` 派生实例，共享连接池/Dispatcher；分别配置：
  - 超时：连接 15 s，读取 25 s（Wenku8/ESJ 页面较大可 30 s）
  - `followRedirects(false)` 用于搜索/详情，自行处理重定向（尤其 Wenku8 搜索 302 与域名跳转）
  - 拦截器：UA、`Accept-Language`、ESJ/Wenku8 的 `Referer`、错误观测
- 图片加载用独立 Coil `ImageLoader`，按源 URL 自动附加 Referer 与 Wenku8 Cookie（通过 `ImageRequest` 的 headers 或拦截器按 host 判断）。
- 限流：每个源一个 `RateLimiter`（互斥锁 + 最小间隔 + 随机抖动），Repository 层并发限制：搜索聚合最多 3 个并行（每源 1 个），预取单源最多 2 个。

### 9.2 错误映射与 UI 呈现

| 场景 | 领域错误 | UI 行为 |
|---|---|---|
| 无网络/DNS/超时 | `Network` | 错误卡 + 重试；有缓存则显示缓存并标“离线” |
| Wenku8 403 + 挑战特征 | `NeedsVerification(WENKU8)` | 专属验证卡/按钮；验证成功自动重试一次 |
| 404 / ESJ 落地页 / Wenku8 出错页 | `NotFound` | “内容不存在或已下架”+ 打开原站 |
| 权限/登录提示 | `PermissionDenied` | “该内容需在原站登录或有更高权限”+ 打开原站 |
| 429/503 | `RateLimited` | 指数退避（1s/2s/4s），仍失败提示稍后再试 |
| HTML 选择器全落空 | `ParseFailed` | “页面结构可能已更新”+ 打开原站；上报到诊断页日志（本地） |
| 绿站 5xx/不可达 | `Remote`/`Network` | 错误卡 + 重试；设置页可改基址/测试连接 |

### 9.3 诊断页

- 设置 → 书源 → 每源一个“测试”按钮：依次请求搜索（固定关键词，如“魔法”/“异世界”/“Re:Zero”）、详情、首章，显示耗时、HTTP 状态、解析条目数，不显示正文。
- 只保存最近一次结果（本地），方便真机联调时快速定位是网络、验证还是解析问题。

---

## 10. 安全、隐私与合规

- 仅 HTTPS；`networkSecurityConfig` 禁止明文流量；Novelia API 基址也只接受 HTTPS。
- WebView 仅用于 Wenku8 验证：限制可访问域名、禁用文件访问/地理定位/多窗口、不暴露 `addJavascriptInterface`；用户离开验证页即销毁 WebView。
- 验证 Cookie 仅保存在内存 `CookieJar`；不写入日志、不上传、不进入备份。WebView 自身持久化由系统 CookieManager 负责，可在设置中“清除验证状态”。
- 不实现任何账号密码登录（首版）；不采集设备标识、不做埋点；无第三方统计 SDK。
- 内容来自第三方站点，本应用不存储、不分发正文；书架/缓存仅本机个人使用；显著位置标注来源并提供“打开原站”。
- 严格限速与缓存，避免对源站造成压力；遇到源站明确限制（403/451/验证）时停止重试并提示用户。
- 版权说明：绿站接口契约参考 `nobYoQ/novelia`（GPL-3.0），**只参考接口文档，不复制其源码**；若未来复用其任何代码，需按 GPL-3.0 履行开源义务。

---

## 11. 测试策略

| 层 | 方式 |
|---|---|
| 解析器 | JVM 单测 + 离线 HTML/JSON 夹具；ESJ 用本次实测页面（脱敏为纯结构样本）；Wenku8 先按文档构造夹具，真机验证后替换为真实页面；Novelia 用真实 JSON 采样 + 字段缺失/空数组/新字段容错测试 |
| 网络 | MockWebServer 测分页参数（绿站 0 起、文库8 1 起、GBK 编码）、302 单结果、403 挑战识别、429 退避 |
| Repository | 假 Source + 内存 Room：缓存命中、TTL、章节 LRU、进度合并、验证后重试一次 |
| UI | 手测主链路 + 关键 Compose UI 测试（书架空态、搜索分区错误卡、目录跳转） |
| 真机联调 | 三源诊断页逐项验收；Wenku8 验证流程至少 2 台网络环境不同的设备；绿站测试直连；弱网/飞行模式测离线阅读 |

**验收主链路（M2 出口）**：冷启动 → 发现页搜索「异世界」→ 三个源分别出现结果（文库8 首次触发验证，验证后自动返回结果）→ 打开一本书 → 详情加载目录 → 开始阅读 → 翻到第二章 → 杀进程 → 重开 → 书架“继续阅读”回到第二章原段落 → 关闭网络仍可读已缓存章节。

---

## 12. 里程碑

| 阶段 | 交付物 | 验收标准 |
|---|---|---|
| **M0 工程底座** | Gradle 工程、Compose 主题与底部导航、`AppContainer`、空页面骨架；组装 Debug APK | 真机/模拟器安装启动无崩溃，三个 Tab 可切换 |
| **M1 书源层** | 统一模型、OkHttp/Jsoup/序列化、ESJ/Novelia/Wenku8 适配器、Room、限流与错误映射、诊断页、解析单测 | 诊断页对 ESJ 与绿站（在可达网络下）实测通过；Wenku8 完成 WebView 验证后可取搜索结果/详情/目录/正文；单测全绿 |
| **M2 主链路** | 书架、发现（三源+全部）、详情、滚动阅读器、进度保存、设置（阅读偏好/内容过滤/书源） | 第 11 节验收主链路全部通过 |
| **M3 体验完善** | 章节离线缓存管理、预取、绿站译文/原文/双语、书签、搜索历史、目录搜索、图片查看、错误态打磨；可选：左右翻页模式、简繁转换 | 离线模式可读缓存章节；绿站三种视图切换无额外请求；弱网/验证过期提示清晰 |
| **M4 发布** | 应用图标/启动页、R8 与资源收缩、签名 Release APK、README 与使用说明、已知限制清单 | Release 包在真机完成一轮回归，无阻断性问题 |

---

## 13. 风险与应对

| 风险 | 影响 | 应对 |
|---|---|---|
| Wenku8 Cloudflare 验证失败/频繁过期 | 文库8 不可用 | WebView 人工验证 + Cookie 复用；状态可见、独立错误分区、不拖累其他源；真机优先验证此流程 |
| Wenku8 页面改版 | 解析失败 | 选择器集中在 Parser；多级回退 + `ParseFailed` 文案；夹具回归 |
| 绿站 API 变更或域名不可达 | 绿站不可用 | 字段全默认值 + `ignoreUnknownKeys`；DTO 单测；API 基址可配置 + 测试连接；真机先验证可达性 |
| ESJ 反爬/限流 | 请求失败或封禁 | 单并发 + ≥ 800 ms 间隔 + 缓存；失败不重试风暴；提供打开原站 |
| 章节过长/大段落列表卡顿 | 阅读体验差 | LazyColumn + 稳定 key；按章加载，不整本加载；图片按需加载 |
| 成人内容合规 | 应用商店/用户体验风险 | 默认过滤 ESJ `18+` 与绿站 R18；关闭过滤需二次确认；不主动推荐 |
| 版权/ToS | 下架或纠纷 | 本地个人阅读工具、不存储分发内容、不绕过权限、标注来源与免责声明；如需公开分发需另行评估各站条款 |
| Rust/Android 工具链配置耗时 | 环境阻塞 | 首版不引入 Rust；JDK 17 + Android SDK 36 + Gradle Wrapper；M0 先跑通最小工程再写业务 |

---

## 14. 需要你确认的决策

以下按推荐值先定，若你不反对就按此实施：

1. **形态**：Android 原生 App（Kotlin + Compose），不做 Web/桌面；工作名 `TriReader`，包名 `com.triread.app`。
2. **系统范围**：minSdk 26（Android 8.0+），compile/target SDK 36，JDK 17。
3. **Rust**：首版不使用，纯 Kotlin；Rust/Cargo 可先不装。
4. **阅读器**：MVP 先做上下滚动 + 章末下一章 + 预取；左右分页/仿真翻页放 M3 之后。
5. **账号与同步**：首版不登录、不发帖、不云同步，全部本地；仅保留打开原站。
6. **绿站范围**：首版只接网络小说的搜索/详情/章节/译文；文库小说（EPUB 下载）与本地导入放 P2。
7. **R18**：默认隐藏 ESJ 18+ 与绿站 R18；设置内可手动开启 ESJ 显示（仍需确认）。
8. **Wenku8**：接受“首次/过期时由你在 App 内 WebView 完成人机验证”的方式。

你确认后，下一步从 M0 开始搭工程；真机（或模拟器）与网络就绪后，先跑 M1 的三源诊断页，把 Wenku8 验证与绿站真实响应一次验通，再进入 M2。

---

## 15. M1 实现状态（2027-01-01）

- **已完成**：统一模型与 `BookSource` 接口；ESJ（Jsoup HTML）、Wenku8（WAP WML + WebView 验证/登录页）、Novelia（JSON）三个适配器；按源限流（ESJ 700ms、文库8 300ms、绿站 300ms）；Room 详情/章节缓存与仓库回退逻辑；书源诊断页（自动三源、单源重测、测试全部、耗时与步骤展示）；错误映射与诊断日志。
- **与最初设计的差异**：文库8 公开阅读主路径从 PC HTML 改为 **WAP 站点**（免 Cloudflare、UTF-8 WML）；PC HTML 解析作为后续账号/插图章节备用，不进入当前构建。WebView 验证/登录页保留并验证通过，Cookie 仅入内存。
- **绿站实测校正**：`updateAt` 为秒需归一化；新增 `baiduParagraphs` 与 `TranslationEngine.BAIDU`；未知字段忽略。
- **调试支持**：Gradle 属性 `debugProxyPort`（默认 0）仅用于调试构建内置本地代理；`tools/dev_proxy.py` 为按域分流开发代理；正式构建不设置代理。
- **测试**：20 个离线单测全部通过（ESJ 6、Wenku8 WAP 7、Wenku8 Mock 1、Novelia Mock 2、仓库缓存 4）；真实样本探针 3 组全部通过；真机 7 轮三源诊断 + WebView 提交流程全部通过。
- **下一步 M2**：基于现有 `BookRepository/ChapterRepository` 实现书架、发现聚合、详情、滚动阅读器与阅读设置。

## 16. M2 视觉与交互参考（MewX Wenku8 客户端 2.0）

参考：`https://github.com/MewX/light-novel-library_Wenku8_Android`（只参考设计风格与交互，不复制代码）。

- **导航**：书架 · 最新 · 排行 · 我的 四栏 → TriReader 保持「书架 · 发现 · 我的」三栏，在发现页内提供「最新 / 排行 / 搜索」二级分段。
- **主题**：经典蓝 + 暖白 + 碳墨深色 + 纯黑 OLED + 全局墨水屏高对比模式（1dp 描边、零过渡动画）。TriReader 在现有 Jade 主色上增加「墨水屏」主题令牌，先做暖白/夜间/纯黑/墨水屏四套。
- **书架**：继续阅读轮播卡片 + 网格/列表视图切换（3D 书脊放 M3 之后）；来源角标与进度保持现有设计。
- **详情与目录**：封面共享元素过渡（M3）、分卷折叠、目录默认定位当前分卷、离线缓存入口。
- **阅读器**：M2 先落地上卷轴滚动 + 实时排版面板（字号/行距/段距/边距/首行缩进/简繁？简繁放 M3）+ 目录聚焦当前分卷；M3 再做左右覆盖/仿真/滑动翻页、插图画廊灯箱、TTS。
- **本地优先**：沿用 Room（可升级 WAL）+ WorkManager 离线缓存；书架、进度、离线章节与阅读统计统一在本地。

---

## 17. M2 实现状态（2027-01-01 下午）

- **已完成主链路**：发现（三源并行搜索 + 浏览分区 + 单源错误隔离 + ESJ 分类/绿站排序与状态筛选 + 加载更多 + 搜索历史）→ 详情（缓存优先、简介/标签/统计、加入书架、继续阅读、分卷折叠目录、目录搜索、当前章高亮、自动入架）→ 滚动阅读器（沉浸式、点击切栏、进度条与章末卡、上一章/下一章、目录抽屉定位当前章、下一章预取、图片块渲染）→ 书架（继续阅读主卡、来源筛选、网格/列表、长按操作面板、移除确认）。
- **阅读设置**：DataStore Preferences 持久化；5 套阅读主题（暖白/护眼/夜间/纯黑/墨水屏）、字号/行距/段距/页边距、首行缩进、绿站译文模式（译文/原文/双语）与引擎（Sakura/GPT/有道/百度）、隐藏 R18 开关（关闭需确认）；「我的 → 阅读偏好」复用同一面板；阅读器内「排版」以底部 Sheet 实时生效。
- **进度模型**：`shelf_books` 表记录 `lastChapterId / lastChapterTitle / lastChapterIndex / lastBlockIndex / lastReadAt / chapterCount`；阅读自动入架；滚动按首可见块保存，离开时经 applicationScope 强制落盘；重进时若章节匹配则恢复 `lastBlockIndex`。真机验证恢复误差 ≤1 段。
- **数据层变化**：Room v2 新增 `shelf_books` + `ShelfDao`（仍用破坏性重建，M3 起改正式 Migration）；新增 `ShelfRepository`、`CatalogRepository`（聚合/错误隔离/成人过滤）、`ReaderSettingsStore`、`ReaderContent.buildRenderEntries`（纯函数，便于单测）。
- **依赖变化**：新增 DataStore Preferences 1.3.0、Coil 3.4.0（3.7.0 需要 compileSdk 37，已降至 3.4.0 保持 compileSdk 36）。
- **测试**：离线单测 36 个全部通过（M1 20 + M2 16）；真机验证：发现浏览/搜索、文库8 详情→阅读→目录跳章→滚动→返回→冷启动续读、ESJ 详情→插图章阅读、夜间主题/字号持久化、书架列表/长按面板、阅读偏好与 R18 确认弹窗；全程 0 崩溃。
- **遗留**：绿站在验收时段网络不可达（仅验证失败隔离），需补真机绿站译文/双语验收；文库8 插图章仍不支持；翻页模式、离线缓存、书签、TTS、简繁在 M3。

---

## 18. M3 实现状态（2027-01-01 傍晚）

- **翻页阅读**：新增 `ReaderPaginator`（纯逻辑分页：段落按高度切页、续页取消首行缩进、段距计入、图片独占一页、代理对不拆字、双语分段）+ `rememberTextMeasure`（Compose TextMeasurer 适配）；`PagedReader` 使用 `HorizontalPager`，支持滑动/点击左右 28% 翻页、中间切栏，首页再前翻进入上一章末页（`initialBlock = -1` 哨兵）、末页为「本章完」页可进下一章；`PageMode` 加入 `ReaderSettings`（默认 `PAGED`，可切 `SCROLL`）。优先级从高到低：分页以段落块为粒度，书签/续读恢复到段落起始页（跨页长段会落在段落开头页）。
- **书签**：Room `bookmarks`（book canonical、chapterId、chapterIndex、blockIndex、preview、createdAt）；`BookmarkRepository` 同位置去重；阅读器顶栏书签入口 + 菜单「添加书签/书签列表」，Toast 反馈，点击跳转跨章/同章（`navSeq` 驱动重定位），可删除。
- **离线缓存**：Room `downloads` 记录 `RUNNING/DONE/PARTIAL/FAILED/CANCELLED`；`DownloadManager` 在 applicationScope 串行下载（复用 `ChapterRepository.ensureCached`、遵守源限流），逐章落库、连续失败 5 章中止、取消/失败保留进度可续传，`remove` 删除该书籍缓存章节与记录；`cacheKey` 使用 `ESCAPE '\'` 前缀删除；`StorageRepository` 统计章节/详情/书签/下载/占用字节（UTF-8 负载长度估算）。
- **UI**：详情页缓存卡片；「我的 → 缓存与存储」页（统计、单本删除、全部清理二次确认）；阅读器插图灯箱（缩放/平移/双击/点按关闭）；目录抽屉章节搜索；阅读器排版面板新增翻页方式。
- **数据库**：DB v3，`MIGRATION_1_2` 与 `MIGRATION_2_3`，去除破坏性重建；真机 v2 覆盖安装验证书架/进度保留。
- **测试**：离线单测 51 个全绿（M3 新增 15：分页 8、书签 3、下载 4）；真机验证翻页/切模式/书签/整本缓存（9/10，失败 1 为文库8 插图章）/断网阅读/存储页；0 崩溃。
- **网络备注**：绿站直连在当前 Wi-Fi 下被 SNI 层 RST（n.novelia.cc 与 cloudflare-dns.com），其他 Cloudflare 域名正常；绿站真机验收顺延至可用网络。
- **后续（M4）**：绿站补测与验收、仿真翻页/上下翻页动画、简繁与 TTS、图标打磨、R8 与签名 Release。


### 18.1 错误排查与日志导出（2027-01-01）

- `util/AppLog`：单例；内存 `ConcurrentLinkedDeque` 最多 600 条（`LogEntry(timestamp, level, tag, message)`），同时写入 `files/logs/triread.log`（>512KB 滚动为 `.1`）；`version: StateFlow<Int>` 驱动排查页刷新；`installCrashHandler()` 记录未捕获异常完整堆栈后交回系统默认处理器；`formatAll()` 生成带头部（版本、设备、导出时间）的文本；`exportToFile()` 输出到 `cache/exports/triread-log-yyyyMMdd-HHmmss.txt`；`clear()` 清空内存与文件。
- `util/LogExport.kt`：`exportAndShareLog` 通过 `FileProvider`（authority `${applicationId}.fileprovider`，`res/xml/file_paths.xml` 暴露 `cache/exports` 与 `files/logs`）发 `ACTION_SEND`；`copyLogToClipboard` 复制完整文本。
- 接入点：`TriReaderApp` 启动/崩溃；`CatalogRepository` 三源请求失败与异常；`BookRepository/ChapterRepository` 失败与缓存回退；`ReaderViewModel/DetailViewModel` 加载失败；`DownloadManager` 开始/失败章节/结束/暂停；`SourceDiagnosticsViewModel` 每步结果与汇总。
- UI：「我的 → 排查 → 错误排查与日志」→ `TroubleshootingScreen`：应用/设备/日志数信息卡、导出日志文件（主按钮 + 顶栏分享图标）、复制、清空（确认框）、最新在上日志列表（级别徽标、标签、时间、等宽消息）；`SourceDiagnosticsScreen` 顶栏新增「导出日志」。
- 测试：`AppLogTest` 4 项；真机验证诊断日志记录、导出文件生成（796B txt）与系统分享面板调起。


## 19. MewX 2.0 视觉对齐第一轮（2027-01-01）

- **全局主题**：`AppTheme` 四档（WARM 暖白 / DARK 夜间 / BLACK 纯黑 OLED / EINK 墨水屏高对比）持久化于 DataStore（`app_theme`），`TriReaderTheme(theme)` 选择对应 ColorScheme 并同步状态栏/导航栏图标明暗；入口「我的 → 阅读偏好 → 应用外观」。阅读器内主题仍独立（5 档阅读主题）。
- **书架**：继续阅读主卡由实心主色卡片改为 MewX 风格浅色描边卡片：顶部「继续阅读」+ 百分比/来源，封面 64dp、书名 titleLarge、上次章节、进度条，底部通栏主按钮「继续阅读 →」；空书架引导卡采用同一语言（图标容器 + 标题说明 + 通栏按钮）；来源筛选 Chips 与 3 列网格/列表保持。
- **验证**：55 单测全绿；真机切换暖白/纯黑/墨水屏并重启保留，深色状态栏图标正常；0 崩溃。
- **遗留对齐项**：发现页「最新/排行/搜索」二级结构、详情页封面共享元素过渡、阅读器仿真翻页动画。
