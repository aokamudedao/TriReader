# 三源阅读器 · 接口调研

> 调研日期：2027-01-01  
> 范围：ESJ Zone（`https://www.esjzone.one/`）、轻小说文库 Wenku8（`https://www.wenku8.net/`）、绿站 Novelia（`https://n.novelia.cc/`）  
> 目标：只整合**公开可读**的搜索、详情、目录、正文；不绕过登录、付费、权限或人机验证。  
> 结论标记：`[实测]` 表示在构建环境真实请求并解析通过；`[源码]` 表示从官方/开源实现核对契约，但当前网络未能在线实测。

---

## 0. 总览

| 源 | 接入协议 | 搜索 | 详情 | 目录 | 正文 | 登录要求 | 主要风险 |
|---|---|---|---|---|---|---|---|
| ESJ Zone | HTML（UTF-8） | `/tags/{关键词}/` | `/detail/{id}.html` | 详情页内嵌 `#chapterList` | `/forum/{bookId}/{chapterId}.html` | 公开页面免登录；受限作品需原站权限 | 站点改版、标签搜索不是全文检索 |
| Wenku8 | HTML（GBK） | `/modules/article/search.php` | `/book/{id}.htm` | `/novel/{cat}/{id}/index.htm` | `/novel/{cat}/{id}/{chapterId}.htm` | 公开章节免登录；部分章节需登录 | Cloudflare 人机验证、GBK 编码 |
| 绿站 Novelia | JSON API | `GET /api/novel`、`GET /api/wenku` | `GET /api/novel/{provider}/{id}` | 详情响应内 `toc` | `GET /api/novel/{provider}/{id}/chapter/{chapterId}` | 公开只读 API 免登录；收藏/历史等需 Bearer JWT | 域名网络可达性、接口字段变化 |

### 实测状态说明

- **ESJ `[实测]`**：`/list/1/`、`/tags/魔法/`、`/detail/1788983302.html`、`/forum/1788983302/579516.html` 均在 2027-01-01 正常返回并解析出完整结构。
- **Wenku8 `[源码]`**：本构建环境的出口 IP 被 Cloudflare 拦截（`403`，页面标题 `Just a moment...` / `请稍候…`，带 `__cf_chl` 参数），Edge 无头/有头尝试也停在人机验证。**接口路径、编码、选择器来自多个开源实现交叉核对，尚未做在线实测**；App 内用 WebView 让用户本人完成验证后复用 Cookie（见设计方案）。
- **Novelia `[源码]`**：契约来自官方开源 Android 客户端仓库 `nobYoQ/novelia`（v0.4.7，源码提交 `4e6978b`）。本构建环境的出口代理无法连接 `n.novelia.cc`，WebFetch 也被内容安全策略拦截，**未做在线实测**；接口路径直接取自 `NoveliaApi.kt`、`BookScreen.kt`、模型文件与契约测试。

---

## 1. ESJ Zone

### 1.1 基础信息

- 基址：`https://www.esjzone.one/`
- 编码：UTF-8
- 请求头：普通浏览器 `User-Agent` + `Accept-Language: zh-CN,zh;q=0.9` 即可
- 章节链接可能返回旧域名（`www.esjzone.cc` / `www.esjzone.me`），统一替换为当前配置的基址

### 1.2 搜索 / 浏览

ESJ 对游客没有可用的全文搜索页：`/search?...`、POST `/search`、`/search/{kw}` 全部返回“論壇 - ESJ Zone”落地页（约 12 KB）。实际可用的检索入口是**标签/关键词页**：

```http
GET /tags/{urlencode(keyword)}/
```

实测 `GET /tags/魔法/` 返回 200（约 71 KB），页面标题为「輕小說 - 原創 - ESJ Zone」，含 40 个主列表卡片（另加侧栏热门/最新，去重后约 52 个详情链接）。

浏览入口：

- `GET /list/1/`：轻小说分类首屏（约 72 KB，40 张卡片，无分页控件）
- `GET /list-21/`：原创小说

分页：列表/标签页首屏没有分页链接，也没有可用的 load-more 接口参数；**首屏即全部结果（40 条）**。请勿高频请求。

#### 卡片结构（列表 / 标签页通用）

```html
<div class="card mb-30" title="雨狐小姐的日常">
  <!-- 可选：<div class="product-badge top">18+</div> -->
  <a class="card-img-tiles" href="/detail/1788983302.html">
    <div class="main-img"><div class="lazyload" data-src="https://.../cover.jpg"></div></div>
  </a>
  <div class="card-body">
    <h5 class="card-title"><a href="/detail/1788983302.html">雨狐小姐的日常</a></h5>
    <div class="card-ep mt-2"><a href="https://www.esjzone.one/forum/1788983302/647225.html">第一百四十一話：風水輪流轉</a></div>
    <div class="card-author"><i class="icon-pen-tool"></i> <a href="/tags/明太子沙律/">明太子沙律</a></div>
    <div class="card-other"><div class="column"><i class="icon-file-text"></i>757,752</div></div>
    <div class="card-other"><div class="column"><i class="icon-eye"></i> 30415</div><div class="column"><i class="icon-heart"></i> 362</div></div>
    ...
  </div>
</div>
```

解析要点：

| 字段 | 选择器 / 规则 |
|---|---|
| 书名 | `.card-title a` 文本；回退 `.card[title]` |
| 详情 ID | `.card-title a[href]` 中 `/detail/(\d+)\.html` |
| 封面 | `.main-img img[src]` 或 `.lazyload[data-src]`；`/assets/img/empty.jpg` 视为无封面 |
| 作者 | `.card-author a` |
| 最新章 | `.card-ep a` |
| 字数 / 浏览 / 收藏 | `.card-other` 数字，按图标 class（`icon-file-text` / `icon-eye` / `icon-heart`）对应 |
| 是否成人 | 卡片含 `.product-badge` 文案 `18+` |

### 1.3 详情（简介 + 目录）

```http
GET /detail/{bookId}.html
Referer: https://www.esjzone.one/
```

实测 `GET /detail/1788983302.html` → 200，约 96 KB。**坑：已下架/不存在/被限制的作品不返回 404，而是 200 + 论坛落地页（约 12 KB，标题「論壇 - ESJ Zone」）。** 解析前先判断 `.col-md-9.book-detail` 或 `#chapterList` 是否存在，不存在则报“作品不可用或已下架”。

| 字段 | 选择器 / 规则 |
|---|---|
| 书名 | `.col-md-9.book-detail h2` |
| 封面 | `.product-gallery img[src]`（外层 `a[href]` 可能是原图） |
| 浏览 / 收藏 / 字数 | `#vtimes` / `#favorite` / `#txt`，去掉千分位逗号 |
| 元信息 | `.book-detail ul.list-unstyled li`：`類型:`、`作者:`、`其他書名:`、`更新日期:`（`yyyy-MM-dd`） |
| 标签 | `section.widget-tags a.tag`（移动/桌面两份，去重） |
| 简介 | `.description`，保留段落文本 |
| 章节 | `#chapterList a[href][data-title]`，按 DOM 顺序 |

#### 目录分组

`#chapterList` 内是平铺的 `<a>` 和 `<details><summary>组名</summary> ... </details>`。按文档顺序遍历：

- 遇到 `summary` → 当前分组名（卷/分卷）
- 遇到 `a[href*="/forum/"]` → 章节，标题取 `data-title`（去首尾空白），章节 ID 取 URL 最后一段数字，如 `579516`
- 链接可能是绝对地址，一律只取路径并拼回配置的基址，不信任其中的域名
- 实测样本共 151 个章节链接，含“人物插图/歷代圖片”等图片章，App 正常展示但可用图标标记

### 1.4 正文

```http
GET /forum/{bookId}/{chapterId}.html
Referer: https://www.esjzone.one/detail/{bookId}.html
```

实测 `GET /forum/1788983302/579516.html` → 200，约 44 KB。

| 字段 | 选择器 / 规则 |
|---|---|
| 章节标题 | 标题区 `h2`（`.single-post-meta h2` 或正文前 `h2`），回退 `<title>` 按 ` - ` 分段 |
| 正文容器 | `div.forum-content`（class 含 `mt-3`） |
| 正文内容 | 容器内 `p`、`img`、`br`；实测为纯 `<p>` + `<br>`，无脚本 |
| 上/下一章 | `.btn-prev` / `.btn-next` 的 `href` 与 `data-title`（**仅作参考**，目录顺序更可靠） |
| 返回目录 | `.view-all[href]` → `/detail/{bookId}.html` |

正文清洗规则：

1. 只取 `.forum-content` 内部；丢弃 `script/style/iframe/ins`。
2. `<p>` 内多个 `<br>` 拆成段落；纯 `&nbsp;`/`<br>` 的空段落丢弃。
3. `<img>` 转为图片块，优先 `data-src`，其次 `src`；相对路径按章节 URL 补全。
4. 输出统一为 `List<Block>`（`Paragraph(text)` / `Image(url)`）。
5. 章节页自带 18+ 弹窗脚本只影响浏览器展示，不影响 HTML 正文；是否过滤由 App 内容分级设置决定。

### 1.5 错误与注意事项

- `403` / `404`：按不可用处理，提示“作品可能已下架或仅登录可见”，提供“打开原站”。
- 详情页返回论坛落地页（HTTP 200）→ 视为 `NotFound`。
- 站点为中文繁体为主，是否需要简繁转换由阅读设置决定（P2 可选）。
- 建议限速：单并发、请求间隔 ≥ 800 ms–1 s，遵守 `robots.txt` 与站点条款。

---

## 2. Wenku8（轻小说文库）

> 说明：以下路径与选择器来自公开实现交叉核对（`mqnu00/wenku8`、`dmzz-yyhyy/LightNovelReaderBackground`、`zynetc/esjzoneCreeper` 等），未在本环境完成在线实测。

### 2.1 基础信息

- 基址：`https://www.wenku8.net/`
- 编码：**GBK / GB2312**。所有 HTML 用 GBK 解码，搜索关键词先按 GBK 做 URL 编码（`URLEncoder` 后用 `%XX` 大写形式）
- 防护：Cloudflare 托管挑战。无有效 `cf_clearance` 时返回 `403`，HTML 含 `Just a moment...`、`请稍候…`、`challenge-platform`、`__cf_chl`
- 请求头：稳定、真实的移动/桌面浏览器 UA；**UA 必须与完成验证的 WebView 一致**，Cookie 至少包含 `cf_clearance`（可选 `PHPSESSID` 等）

### 2.2 搜索

```http
GET /modules/article/search.php?searchtype=articlename&searchkey={GBK_URL_ENCODE(keyword)}&page={page}
```

- `searchtype=articlename`：按书名搜索
- `page` 从 1 开始（公开实现默认第 1 页）
- 若**唯一命中**：返回 `302`，`Location: /book/{id}.htm`（用 `allow_redirects=false` 捕获）
- 否则返回结果页：
  - 作品链接：`a[href^="/book/"]`，ID 取 `/book/(\d+)\.htm`
  - 分页总数：`em#pagestats` 文本形如 `1/3`
  - 搜索结果页的卡片选择器各版本略有差异，建议解析：每个含 `a[href^="/book/"]` 的 `tr` 或父级块，取链接文本为书名；作者/字数/更新时间为该块内其余单元格文本（若存在）

### 2.3 详情

```http
GET /book/{bookId}.htm
```

已知结构（以 2022–2023 年页面为准，解析时做多重回退）：

| 字段 | 选择器 / 规则 |
|---|---|
| 错误页 | `.blocktitle` 文本含“错误” → `NotFound` |
| 书名 / 作者 | `<title>` 形如 `{书名}-{作者}-轻小说文库`；书名回退 `#content td span b` |
| 封面 | `#content table td img` 中第一张站内封面（`src` 含 `/pics/` 或 `files/article/image`）；相对 URL 补全 |
| 简介 | 查找包含“内容简介”的 `span`，取其后一个 `span` 的文本；把 `<br>` 转成换行 |
| 元信息 | 详情表格文本中匹配：`小说状态：`、`最新章节：`、`更新时间：`、`字数：` 等标签 |
| 目录链接 | 文本为“小说目录”的 `<a href>`，通常形如 `/novel/{cat}/{bookId}/index.htm`；**不要硬编码 `{cat}`**，必须从页面取 |

> 旧实现里还有 `http://app.wenku8.com/android.php` 的 Base64 `request` 元数据接口；2027-01-01 实测该地址只返回 `Welcome`，已不可用，不要依赖。

### 2.4 目录（分卷 + 章节）

```http
GET {目录链接，例如 /novel/1/1508/index.htm}
Referer: https://www.wenku8.net/book/{bookId}.htm
```

| 字段 | 选择器 / 规则 |
|---|---|
| 分卷 | 带 `colspan` 的 `td`，通常 `class="vcss"`，文本为卷名 |
| 章节 | `td.ccss a`（以及任何带 `a[href]` 的普通 `td`），文本为章节名 |
| 章节 ID / 路径 | 取 `a[href]`，如 `579516.htm` 或 `/novel/1/1508/579516.htm`；**相对目录 URL 解析**得到完整地址 |
| 章节 ID 提取 | 路径最后一段去 `.htm` 后的数字 |
| 错误页 | `#content table caption` 文本含“出错啦/不存在” → `NotFound` |

解析顺序：遍历目录页的 `td`，遇到分卷 `td` 开启新 `VolumeGroup`，遇到带链接的 `td` 追加 `ChapterRef(volumeIndex, title, url)`。空分卷保留标题即可。

### 2.5 正文

```http
GET {章节完整 URL，由目录链接解析得到，通常是 /novel/{cat}/{bookId}/{chapterId}.htm}
Referer: {目录 URL}
```

| 字段 | 选择器 / 规则 |
|---|---|
| 章节标题 | `div#title`（注意：不是页面 `<title>`） |
| 正文 | `div#content`（章节页的正文容器） |
| 错误页 | `#content table caption` 含“出错啦/不存在” → `NotFound` |
| 上一章 / 下一章 | 优先用目录计算；页面若有“上一节/下一节”链接可作补充 |

正文清洗：

1. 文本节点按 `<br>` 与块级标签转为段落，去空行。
2. 去除广告/来源尾巴：
   - `本文来自 轻小说文库(http://www.wenku8.com)`
   - `最新最全的日本动漫轻小说 轻小说文库(http://www.wenku8.com) 为你一网打尽！`
   - 以及类似 `轻小说文库(www.wenku8.com)` 的变体（正则清洗）
3. `<img>` 转图片块；图片一般在插图章，URL 可能为相对路径或 `https://...`；加载图片时带 `Referer: https://www.wenku8.net/` 与 Wenku8 Cookie（`<img>` 在 App 内通过 OkHttp 拉取后渲染，避免 WebView 热链/防盗链问题）。
4. 输出统一 `List<Block>`。

### 2.6 榜单 / 发现（P1，可选）

```http
GET /modules/article/toplist.php?sort={sort}&page=1
```

`sort` 取值：`allvisit`（总点击）、`allvote`、`monthvisit`、`monthvote`、`weekvisite`、`weekvote`、`dayvisit`、`dayvote`、`postdate`、`lastupdate`、`goodnum`、`size`。列表页为 GBK HTML，解析 `a[href^="/book/"]` 与 `#pagestats` 即可，字段可较粗（书名 + 封面可后续补查详情）。**受同一 Cloudflare 验证约束，建议放在 P1，并允许“验证失败时只保留搜索功能”。**

### 2.7 Cloudflare 处理策略（关键）

不在服务端/客户端做验证码破解。采用**用户本人完成的 WebView 验证 + Cookie 复用**：

1. 请求返回 `403`/`503` 且响应体命中挑战特征（`Just a moment`、`请稍候`、`challenge-platform`、`__cf_chl`）→ 抛出 `SourceError.NeedsVerification`。
2. 展示引导页，用户点击“去验证”打开内置 WebView 加载 `https://www.wenku8.net/`，WebView 与 OkHttp 使用**同一 UA**。
3. 用户在 WebView 里完成 Cloudflare 验证（必要时登录以读取有权限章节）。
4. 页面稳定停在 Wenku8 正常页面后，读取 `CookieManager.getInstance().getCookie(url)`，解析并注入 OkHttp `CookieJar`（仅内存，不落盘）。
5. 自动重试原请求一次；仍失败则提示“验证未通过或已过期”，允许重试。
6. `cf_clearance` 过期后重复上述流程。

### 2.8 错误与注意事项

- 响应编码强制 GBK，不要用 `Content-Type` 里的 charset（可能缺失或写错）。
- 章节 URL 中的 `{cat}` 可能不是 `1`（公开实现出现过 `novel/2/...` 的写法），**唯一可靠方式是从目录页链接解析**。
- 搜索关键词必须 GBK 编码，UTF-8 直传会返回 0 结果或乱码。
- 限速：单并发，请求间隔 ≥ 1.2 s；章节批量缓存时串行 + 退避。
- 网站有登录权限章节，App 不绕过；失败时提示“该章需在原站登录/权限不足”，提供打开原站。

---

## 3. 绿站 Novelia

> 说明：以下契约来自官方开源客户端 `nobYoQ/novelia`（GPL-3.0-only，v0.4.7，提交 `4e6978b`）。**只参考接口与字段，不复制其源码**。

### 3.1 基础信息

- 基址：`https://n.novelia.cc/api/`（可配置，方便替换镜像/线路）
- 协议：HTTPS JSON，UTF-8
- 公开只读接口：匿名可访问，**不需要** `Authorization`
- 登录接口（P2，可选）：`POST https://auth.novelia.cc/api/v1/auth/login`，body `{app:"n", username, password}`，之后 `Authorization: Bearer {jwt}`；收藏/历史/社区才需要
- 请求头：`Accept: application/json`，普通浏览器/移动端 UA
- 分页：**page 从 0 开始**，`pageNumber` 是总页数，`items` 为当前页
- 限速：单并发或低并发，间隔 ≥ 300 ms；列表/详情做 5–30 分钟内存缓存

### 3.2 网络小说列表 / 搜索

```http
GET /api/novel?page=0&pageSize=20&query={关键词}&provider={providers}&type=0&level=1&translate=0&sort=0
```

| 参数 | 含义 | 取值 |
|---|---|---|
| `page` | 页码（0 起） | `0,1,2...` |
| `pageSize` | 每页条数 | 默认 20 |
| `query` | 查询表达式 | 普通关键词；支持高级语法：空格=AND、`\|`=OR、`"短语"`、`-排除`、`标签$`、`>章节数` / `<章节数` |
| `provider` | 原始书源，逗号分隔；不传时官方客户端发送全部 | `kakuyomu,syosetu,novelup,hameln,pixiv,alphapolis` |
| `type` | 连载状态 | `0` 全部、`1` 连载中、`2` 已完结、`3` 短篇 |
| `level` | 分级 | `1` 一般向；`2` R18；`0` 全部（需要账号权限，匿名不要使用） |
| `translate` | 已有译文 | `0` 全部、`1` GPT、`2` Sakura |
| `sort` | 排序 | `0` 更新、`1` 点击、`2` 相关度 |

响应：`Page<WebOutline>`

```json
{
  "pageNumber": 12,
  "items": [
    {
      "providerId": "syosetu",
      "novelId": "n1234ab",
      "titleJp": "作品原名",
      "titleZh": "作品中文名",
      "type": "連載中",
      "attentions": [],
      "keywords": ["異世界", "魔法"],
      "extra": null,
      "favored": null,
      "lastReadAt": null,
      "total": 320,
      "jp": 320,
      "youdao": 0,
      "gpt": 318,
      "sakura": 0,
      "updateAt": 1767196800000
    }
  ]
}
```

字段说明：`titleZh` 可能为空 → 回退 `titleJp`；`total` 为原文章数；`jp/youdao/gpt/sakura` 为各版本已译章数；时间戳为 epoch 毫秒。列表项**没有封面字段**，App 用排版封面。

### 3.3 网络小说详情 / 目录

```http
GET /api/novel/{providerId}/{novelId}
```

`{providerId}/{novelId}` 即 `BookRef.key`，例如 `GET /api/novel/syosetu/n1234ab`。响应 `WebDetail`：

```json
{
  "wenkuId": null,
  "titleJp": "作品原名",
  "titleZh": "作品中文名",
  "authors": [{ "name": "作者名", "link": null }],
  "type": "連載中",
  "attentions": [],
  "keywords": ["異世界"],
  "points": 1234,
  "totalCharacters": 1234567,
  "introductionJp": "原文简介",
  "introductionZh": "中文简介",
  "glossary": {},
  "toc": [
    { "titleJp": "第一章", "titleZh": "第一章 中文", "chapterId": "ch_001", "createAt": 1700000000000, "depth": 0, "epubFragment": null },
    { "titleJp": "第二卷", "titleZh": "第二卷", "chapterId": null, "createAt": null, "depth": 0, "epubFragment": null }
  ],
  "visited": 1000,
  "syncAt": 0,
  "favored": null,
  "lastReadChapterId": null,
  "jp": 320,
  "youdao": 0,
  "gpt": 318,
  "sakura": 0,
  "updateAt": 1767196800000
}
```

解析要点：

- 标题：`titleZh` 非空优先，否则 `titleJp`
- 简介：`introductionZh` 非空优先，否则 `introductionJp`
- `toc[].chapterId == null` 的项是**分卷/分组标题**，不可点击，也不计入章节数；按顺序分组为 `VolumeGroup`
- 章节标题：`titleZh` 非空优先，否则 `titleJp`；`depth` 可用于缩进
- 更新时间：`updateAt` 优先；列表项的 `updateAt` 是目录变动时间，不要与章节 `createAt` 推导值混用
- 未登录用户只应传 `level=1`，列表里不会出现 R18 内容

### 3.4 章节正文

```http
GET /api/novel/{providerId}/{novelId}/chapter/{chapterId}
```

响应 `Chapter`：

```json
{
  "titleJp": "第一章",
  "titleZh": "第一章 中文",
  "novelTitleJp": "作品原名",
  "novelTitleZh": "作品中文名",
  "prevId": "ch_000",
  "nextId": "ch_002",
  "paragraphs": ["原文段落1", "原文段落2", "<图片>https://.../illust.jpg"],
  "youdaoParagraphs": null,
  "gptParagraphs": ["译文1", "译文2", "<图片>https://.../illust.jpg"],
  "sakuraParagraphs": null
}
```

正文规则：

- `paragraphs`：原文段落；翻译版本分别放在 `sakuraParagraphs` / `gptParagraphs` / `youdaoParagraphs`，可能为 `null` 或 `[]`
- 中文默认译文优先级：**Sakura → GPT → 有道 → 原文**（某一版本为空则回退下一项）；UI 明确显示当前译文来源
- 原文模式：显示 `paragraphs`
- 双语模式：按段落索引配对 `paragraphs[i]` 与所选译文 `translated[i]`，长度不一致时以较长者为准并留空格
- 插图：段落字符串以 `<图片>` 开头，后面是 http/https 图片 URL，转为图片块
- `prevId` / `nextId` 是相邻章节 ID；可能为空（首/末章）。若缺失或不一致，以目录顺序兜底
- `titleZh` 为空时回退 `titleJp`

### 3.5 文库小说（Wenku）与文件下载（P2）

- 列表：`GET /api/wenku?page=0&pageSize=20&query=&level=0`，`level`：`0` 全部、`1` 轻小说、`2` 轻文学、`3` 文学、`4` 非小说、`5` R18 男性向、`6` R18 女性向（匿名最多用 0–4）
- 详情：`GET /api/wenku/{id}` → `WenkuDetail`，含 `volumes`（出版卷）、`volumeJp`/`volumeZh`（文件）、`webIds` 等
- 文件下载：`GET /api/wenku/{id}/file/{volume}?mode=zh&translationsMode=priority&type=epub&filename=...&translations=sakura&translations=gpt`（`translations` 可重复；网络小说为 `/api/novel/{provider}/{id}/file?...`）
- 输出形态是 **EPUB/TXT 文件**，不是章节 JSON。要阅读需下载后本地解析 EPUB，建议放 P2，不纳入首版阅读主链路。

### 3.6 错误码与注意事项

| HTTP | 含义 | 处理 |
|---|---|---|
| `401` | 未登录或令牌过期 | MVP 的公开接口不应出现；出现则提示稍后重试 |
| `403` | 无权限/分级限制 | 提示“当前内容不可用”，不要用旧缓存掩盖 |
| `404` | 内容不存在或未收录 | `NotFound`，提供原站搜索 |
| `429` | 限流 | 指数退避，降低并发 |
| `5xx` | 服务端异常 | 重试 1–2 次，失败保留缓存内容 |
| 网络不可达（尤其 n.novelia.cc） | 线路问题 | 可配置 API 基址 / 自定义线路；超时 15–20 s；明确错误提示 |

- 该 API 为第三方站点接口，可能随版本变动；所有 DTO 字段给默认值并忽略未知字段（`ignoreUnknownKeys = true`）。
- 官方客户端使用 ECH 原生库，并支持镜像；我们的 App 首版用标准 HTTPS，不引入 ECH/Go 工具链。若目标网络必须 ECH，再作为专项风险处理。

---

## 4. 统一领域模型映射

| 统一字段 | ESJ | Wenku8 | Novelia |
|---|---|---|---|
| `BookKey` | `esj:{detailId}` | `wenku8:{bookId}` | `novelia:{providerId}/{novelId}` |
| 书名 | `h2` 文本 | `<title>` 第一段 / DOM | `titleZh ?: titleJp` |
| 作者 | `li 作者` / `.card-author` | `<title>` 第二段 | `authors[].name` |
| 封面 | `.product-gallery img` | `#content` 内封面 `img` | 无 → 排版封面 |
| 简介 | `.description` | “内容简介”后的 `span` | `introductionZh ?: introductionJp` |
| 标签 | `a.tag` | 无（可用分类代替） | `keywords` |
| 章节数 | 目录链接数 | 目录链接数 | `toc.count { chapterId != null }` |
| 分组 | `<details><summary>` | `td.vcss` | `toc` 中 `chapterId == null` 项 |
| 章节 ID | URL 最后一段数字 | URL 最后一段去 `.htm` | `chapterId` |
| 正文 | `.forum-content` | `#content` | `paragraphs` + 译文数组 |
| 成人内容 | 卡片 `18+` / 标签 `R18` | 基本无 | `level` 参数（匿名固定 1） |

---

## 5. 调研待办（进入编码前/并行）

1. **真机网络验证**：在目标手机上分别请求三站，确认 `n.novelia.cc` 是否可直连、Wenku8 是否触发 Cloudflare。
2. **Wenku8 WebView 验证流程实测**：完成验证后，OkHttp 带 Cookie + 同 UA 是否可稳定抓取搜索/详情/目录/正文；记录 `cf_clearance` 有效期与失效表现。
3. **Novelia 真机响应采样**：用 `curl` 保存列表、详情、章节真实 JSON 各 2–3 份，校对字段名与空值（本文档字段来自源码，不排除线上有增补字段）。
4. **ESJ 已实测**，编码前把样本 HTML 固化为 JVM 解析单测夹具。

---

## 6. M1 实测补充（2027-01-01 真机 + 真实样本）

### 6.1 文库8：WAP 公开路径（取代 PC 页作为公开阅读主路径）

- 入口：`http://wap.wenku8.com/` → 302 → `http://www.wenku8.net/wap/article/`。UTF-8 WML 1.1，**不触发浏览器人机验证**；PC 页面 `www.wenku8.net/book/...` 在部分网络仍被 Cloudflare 403 拦截。
- 注意 UA：Cloudflare 对 WAP 请求也看 UA，使用桌面/curl UA 可能返回 403；App 统一使用移动 Chrome UA。
- 搜索：`GET /wap/article/search.php?action=search&searchtype=articlename&searchkey={UTF-8 URL 编码}`（POST 不生效）；返回最多 50 条，无分页。链接 `articleinfo.php?id={id}`，文案 `《书名》作者`。
- 详情：`GET /wap/article/articleinfo.php?id={id}`。`<card title="书名">`、封面 `img.wenku8.com/image/...`、`作者:`、`类别:`、`状态:`、`字数:`、`更新:yy-MM-dd`、`[作品简介]` 到页脚前为简介。
- 目录：`GET /wap/article/readbook.php?aid={id}`，每页约 18 章，页脚 `[1/8]` 给出总页数；后续 `&page=N`。`〖卷名〗` 为分卷标题，`readchapter.php?aid={id}&cid={cid}` 为章节；分卷标题可能落在上一页末尾，跨页分组需携带 trailingVolume。
- 正文：`GET /wap/article/readchapter.php?aid={id}&cid={cid}&psize=20000`（`psize` 可到 20000，约一次取完整章；仍以 `[1/N]` 判断，剩余页 `&page=2..N` 合并）。正文在页头 `《书名》章节名` 与 `[1/N]` 导航之后、`[x/y]` 结束标记之前；过滤 `加入书签 / 设置|大|中|小 / n字/页 / 联系管理员 / (c) 轻小说文库` 等行。
- 插图章：正文只给“本章节是纯图片内容，请访问文库电脑版网页浏览！”，WAP 无图片 → `SourceError.Unsupported`。
- 登录/权限：WAP 跳转 `login.php` 或纯图片章提示时，需 WebView 登录账号；WebView 仍走 HTTPS 主站，可自动通过 Cloudflare 后停在登录页。

### 6.2 绿站 Novelia：真实响应校正

- 列表 `pageSize` 被服务端遵守；`pageNumber` 是**总页数**（`pageSize=3` → 3334；`pageSize=20` → 500）。`hasMore = page + 1 < pageNumber` 正确。
- 列表项 `updateAt` 是 **Unix 秒**（如 `1798196991`），App 统一转为毫秒（`< 1e11` 时 ×1000）。
- 详情 `toc` 实测 686 项（1 个分卷标题 + 685 章），首项无 `chapterId`；`chapterId` 为字符串（`"1"`, `"2"`…）。
- 章节新增 `baiduParagraphs` 字段（百度译文），与 `sakuraParagraphs / gptParagraphs / youdaoParagraphs` 并列；App 已加入 `TranslationEngine.BAIDU`，默认优先级 Sakura → GPT → 有道 → 百度 → 原文。未知字段（如 `baidu` 计数）被忽略。
- 章节 `paragraphs` 可能以空字符串开头，映射时过滤空段；首章 `prevId` 缺省、`nextId="2"`。

### 6.3 真机联调结论

- 测试网络（校园网）到 Cloudflare 的直连全部失败（WAP 403、ESJ 超时、Novelia 重置或超时）；通过 PC 代理 + `adb reverse` 后三源均稳定。说明 App 侧协议/解析无问题，失败属于网络环境。
- 真机诊断结果（2027-01-01）：ESJ 搜索 40 条/一般向 28 条、详情 47 章 4 分组、首章 6514 字；文库8 搜索 50 条、详情 142 章 13 分卷、首章 11577 字 339 块；绿站列表 20 条/500 页、详情 270 章 18 分组 4 种译文、首章原文 5556 字 319 块（实时数据会变化）。
