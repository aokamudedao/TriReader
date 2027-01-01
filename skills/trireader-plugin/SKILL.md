---
name: trireader-plugin
description: 为开源 Android 阅读器 TriReader 编写、调试或修改 JavaScript 书源插件（.js）。当用户要求为 TriReader 写插件、开发自定义书源、接入第三方小说网站搜索/详情/目录/正文/源站评论接口、或修复已有 TriReader 插件时使用。
---

# TriReader 书源插件编写 Skill

## 1. 运行模型与硬性约束

TriReader 使用 **Rhino 1.8.0** 在后台 IO 线程（解释模式 `optimizationLevel = -1`）执行 `.js` 插件脚本。

- **文件格式**：UTF-8 编码的纯 `.js` 文件。导入后宿主会校验语法与元数据。
- **没有浏览器或 Node 环境**：禁止在插件里使用 `fetch`、`XMLHttpRequest`、`window`、`document`、`localStorage`、`require`。**所有网络请求必须用宿主注入的全局 `http` 对象**，HTML 解析用全局 `html` 对象。
- **推荐语法**：使用 `var`、`function` 和普通字符串拼接（ES5 写法兼容性最好；Rhino 虽支持 ES6 但不支持浏览器 API）。
- **超时与异常**：单次接口调用超过 **20 秒**会被宿主指令计数超时机制强制终止；插件接口抛异常会被宿主捕获并显示为错误提示，但应避免向宿主返回非法结构。
- **返回值约定**：所有接口函数可以直接 `return { ... }` 返回 JS 对象，也可以 `return JSON.stringify(obj)` 返回 JSON 字符串，宿主都会自动转换为 JSON 处理。**字段名必须严格区分大小写**。

## 2. 全局元数据对象 `plugin`（必须声明）

每个插件脚本顶部必须声明全局 `plugin` 对象：

```javascript
var plugin = {
    id: "my_book_source",       // 必填：2~32 位，正则 ^[a-z0-9][a-z0-9_]{1,31}$（小写字母开头，仅限小写字母/数字/下划线）
    name: "我的书源",            // 必填：界面显示名称
    version: "1.0.0",           // 必填：版本号字符串
    author: "作者名",            // 可选
    description: "一句话介绍",    // 可选
    baseUrl: "https://example.com", // 可选：源站域名，用于显示与兜底
    capabilities: {
        browse: true,           // 是否实现 browse 榜单浏览（默认 true）
        comments: true,         // 是否实现 comments 评论读取（默认 false）
        postComment: false,     // 是否实现 postComment 发表评论（默认 false）
        login: false            // 是否实现 login（预留能力字段）
    }
};
```

## 3. 开放给插件的全部接口函数

宿主书源接口（搜索、浏览、详情、目录、章节正文、评论读取/展开全文/发表）全部对插件开放。`page` 页码一律 **从 0 开始**。

### 3.1 `search(query, page, filtersJson)` — 搜索（必需）
- 入参：`query`（关键词字符串）、`page`（0 开始的页码）、`filtersJson`（过滤条件 JSON 字符串，如 `"{\"hideAdult\":false}"`，可忽略不解析）。
- 返回 `{ items: [...], hasMore: true }`，单个书籍字段：
  - `bookId`（**必需**，源站内部书籍 ID，字符串或数字；宿主会自动加上插件命名空间存为 `plugin:<插件id>/<bookId>`）
  - `title`（必需）、`author`、`coverUrl`（完整图片 URL）、`description`、`tags`（字符串数组）、`wordCount`（数字）、`isAdult`（布尔）、`statusText`（状态短句）

### 3.2 `browse(page, filtersJson)` — 榜单/推荐列表（可选，`capabilities.browse`）
- 返回结构与 `search` 相同。当用户在插件页不输入关键词时调用此函数展示榜单。

### 3.3 `detail(bookId, filtersJson)` — 详情与目录（必需）
- 返回对象字段：
  - `title`、`author`、`coverUrl`、`description`、`tags`、`wordCount`、`isAdult`、`sourceUrl`（网页详情页链接）
  - 目录用 **`chapters`** 数组（扁平）或 **`groups`** 数组（分卷分组）二选一：
    - `chapters: [ { "id": "章节唯一ID", "title": "第1章 标题" }, ... ]`
    - `groups: [ { "title": "第一卷", "chapters": [ { "id": "...", "title": "..." } ] } ]`
- **关键规则**：`chapters` 中每个章节的 `id` 必须是后续调用 `chapter(bookId, chapterId)` 时**能够定位到正文的唯一字符串**（例如章节数字 ID、完整路径或 URL，URL 中如含 `/` 也可安全使用，但不要为空字符串）。

### 3.4 `chapter(bookId, chapterId)` — 章节正文（必需）
- 返回对象字段：
  - `title`：章节标题
  - 正文二选一：
    - `content`：**换行 `\n` 分隔的纯文本段落**（最简单写法，宿主自动按换行切成段落）
    - `blocks`：结构化段落数组 `[{ "type": "text", "text": "..." }, { "type": "image", "url": "https://..." }]`（适合图文混排或插图章节）
  - `prevId` / `nextId`（**强烈建议提供**）：上一章和下一章的章节 `id`。提供后阅读器「直接翻下一章」和多章后台预缓存会按链正常工作；目录完整时宿主也可通过目录推导。

### 3.5 `comments(bookId, chapterId, page)` — 源站评论读取（可选，`capabilities.comments`）
- 入参 `chapterId` 为当前章节 ID（详情页传入时为第一章 ID，也可能为空字符串）。
- 返回 `{ "items": [...], "total": 100, "hasMore": true }`，单条评论字段：
  - `id`（字符串）、`author`（作者名）、`content`（评论文本）、`createdAt`（时间字符串，如 `"2027-01-01 12:00"`）
  - 可选：`floor`（楼层如 `"#1"`）、`replyCount`（回复数）、`title`（书评标题）、`reviewId`（长书评 ID，配合 `commentBody` 展开）、`replies`（回复数组，结构与评论相同）

### 3.6 `commentBody(bookId, commentId)` — 长评论展开全文（可选）
- 当列表里的评论只展示标题、点击需要拉全文时实现。返回纯文本字符串（或 `{ "content": "全文" }`）。`commentId` 来自评论的 `reviewId`（优先）或 `id`。

### 3.7 `postComment(bookId, chapterId, content, rootId)` — 发表评论（可选，`capabilities.postComment`）
- 入参 `content` 为评论正文，`rootId` 为回复目标评论 ID（顶层评论时为空字符串）。
- 返回 `{ "success": true }`（或 `true`）。

### 3.8 `checkConnection()` — 自检（可选）
- 返回 `{ "ok": true, "message": "连接正常" }`。

## 4. 宿主桥接工具 API（JS 内直接调用）

### 4.1 HTTP 请求 `http`
所有方法在后台线程**同步返回**对象，JS 可直接读属性：
- `http.get(url)` 或 `http.get(url, headersJsonString)`
- `http.post(url, bodyString)` 或 `http.post(url, bodyString, headersJsonString)`（默认 Content-Type 为 `application/x-www-form-urlencoded; charset=utf-8`；发送 JSON 时在 headers 传 `"{\"Content-Type\":\"application/json\"}"`）
- 返回对象字段：`code`（HTTP 状态码数字，网络异常为 -1）、`body`（响应文本字符串）、`ok`（2xx 时 true）、`url`（最终 URL）、`headers`（对象）
- **自动 Cookie 会话**：内置 HTTP 客户端自动保存 `Set-Cookie` 并在后续请求自动携带 Cookie（App 会话期内有效），所以插件只需先调用登录接口，后续请求即自动带登录态！
- `http.cookie(url)`：读取系统 WebView 在该 URL 下的 Cookie 字符串（可用于复用用户在 App WebView 里登录好的 Cookie，如 ESJ 验证态或文库8 登录 Cookie）。
- 注意编码：响应体按 HTTP 标准字符集解码为字符串。遇到网页源码中文字符乱码时优先使用站点 UTF-8 JSON 接口，或在 HTML 解析前先检查编码。

### 4.2 HTML 解析 `html`（基于 Jsoup）
- `html.text(htmlString, cssSelector)` → 第一个匹配元素的纯文本（自动去 HTML 标签解码实体）
- `html.attr(htmlString, cssSelector, attrName)` → 第一个匹配元素的属性值（如 `"href"`、`"src"`）
- `html.allText(htmlString, cssSelector)` → 匹配元素文本数组（JS 中可直接用 `.length` 和 `arr[i]` 循环）
- `html.allAttr(htmlString, cssSelector, attrName)` → 属性数组
- `html.clean(htmlString)` → 整段 HTML 转纯文本

### 4.3 工具与加解密 `util`
- `util.urlEncode(s)` / `util.urlDecode(s)`（UTF-8 URL 编码）
- `util.md5(s)` / `util.sha256(s)` → 十六进制小写摘要
- `util.base64Encode(s)` / `util.base64Decode(s)`
- `util.aesGcmDecrypt(sessionKeyB64, contentB64, ivB64, tagB64)` → 解密字符串（密钥算法为 `SHA-256(Base64解码(sessionKeyB64))` 作为 AES-256 密钥，IV 12 字节，tag 16 字节，适合加密正文接口）

### 4.4 日志 `console`
- `console.log(msg)` / `console.info(msg)` / `console.warn(msg)` / `console.error(msg)`：写入 App 内部运行日志（Tag 为 `Plugin`），可在「我的 → 错误排查与日志」中查看，便于调试解析失败。

## 5. 最小可运行模板

```javascript
var plugin = {
    id: "my_source",
    name: "我的自定义书源",
    version: "1.0.0",
    author: "me",
    baseUrl: "https://example.com",
    capabilities: { browse: true, comments: false, postComment: false }
};

function search(query, page, filtersJson) {
    var url = "https://example.com/api/search?q=" + util.urlEncode(query) + "&page=" + (page + 1);
    var r = http.get(url, "{\"Accept\":\"application/json\"}");
    if (!r.ok) throw new Error("搜索请求失败 HTTP " + r.code);
    var data = JSON.parse(r.body);
    var items = [];
    var list = data.list || [];
    for (var i = 0; i < list.length; i++) {
        items.push({
            bookId: String(list[i].id),
            title: list[i].name || "未命名",
            author: list[i].author || "",
            coverUrl: list[i].cover || "",
            description: list[i].intro || ""
        });
    }
    return { items: items, hasMore: items.length > 0 };
}

function detail(bookId, filtersJson) {
    var r = http.get("https://example.com/api/book/" + bookId);
    var d = JSON.parse(r.body);
    var chapters = [];
    for (var i = 0; i < d.chapters.length; i++) {
        chapters.push({ id: String(d.chapters[i].cid), title: d.chapters[i].title });
    }
    return { title: d.name, author: d.author, description: d.intro || "", chapters: chapters };
}

function chapter(bookId, chapterId) {
    var r = http.get("https://example.com/chapter/" + bookId + "/" + chapterId);
    // 若返回 HTML 片段，用 html 解析出段落
    return {
        title: "章节 " + chapterId,
        content: html.text(r.body, "div.content")
    };
}
```

## 6. 写插件工作流程（AI 执行建议）

1. **先确认目标站点可达接口**：用 `curl` 或 WebFetch 探测目标站是 HTML 页面还是 JSON API，拿到 1 个真实响应样本（HTTP 状态码、字段路径或 CSS 选择器），**不要凭猜测编字段名或选择器**。
2. **编写脚本**：按第 5 节模板写出完整 `.js` 文件，保存为 UTF-8。
3. **自测逻辑**：如果本机有 `node`，可用简单 mock 掉 `http`/`html`/`util` 对象的方式本地跑通 `search -> detail -> chapter` 数据转换；无 Node 则重点人工核对字段与循环边界。
4. **引导导入测试**：让用户在 TriReader 手机端进入「我的 → 常规设置 → 插件 → 导入 .js 插件」，选择该 `.js` 文件，然后点「搜索此书源」验证搜索 → 详情 → 正文 →（如有）评论。
5. **排错**：若解析结果为空，先确认是否使用了 `window`/`document`/`fetch` 等不存在对象，或 `detail` 返回的章节 `id` 在 `chapter` 中未能正确拼接 URL；查看应用内「错误排查与日志」里 Tag 为 `Plugin` 的日志。
