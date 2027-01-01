# TriReader

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL%203.0-blue.svg)](./LICENSE)

**TriReader 是一个开源的多源聚合 Android 轻小说阅读器**，整合 **ESJ Zone**、**轻小说文库（Wenku8）**、**绿站（Novelia）** 与 **韩轻站（Leger / Novalpie）**，支持本地 **TXT / EPUB** 文件导入阅读，并提供**开放的 JavaScript 书源插件系统**，任何人都可以为它编写第三方书源插件。

基于 Kotlin + Jetpack Compose（Material 3）原生开发，采用简洁实色卡片界面（无玻璃叠层），内置多章预缓存、源站评论区、云端收藏导入、离线缓存、首次引导与应用内检查更新。

- 当前版本：**1.2.2**（versionCode 9）
- 下载安装：[GitHub Releases 下载最新签名 APK](https://github.com/aokamudedao/TriReader/releases/latest)（Android 8.0 及以上）
- 开源协议：**GPL-3.0**（详见根目录 [`LICENSE`](./LICENSE)）
- 仓库地址：https://github.com/aokamudedao/TriReader
- 系统要求：Android 8.0（API 26）及以上，适配至 Android 16（API 36）
- 隐私说明：书架、阅读进度、书签与账号凭据均保存在本机，应用不存储或分发作品正文

---

## 功能一览

### 插件系统（开放全部书源接口）
- **设置入口**：「我的 → 常规设置 → 数据与排查 → 插件」（或常规设置页直接点击「插件」）进入「插件管理」。
- **插件管理功能**：导入 `.js` 插件脚本、一键安装内置离线示例插件并立即体验、启用 / 停用开关、查看插件版本与开放能力标签（榜单 / 评论 / 发评）、二次确认卸载。
- **插件内浏览与搜索**：每个已启用插件有独立的「搜索此书源」入口，支持输入关键词搜索或无关键词浏览榜单；插件书籍与内置书源共享同一套详情页、目录、阅读器、章节缓存、多章预缓存、书签进度与书架存储。
- **向插件开放的全部接口**：搜索 `search`、榜单 `browse`、详情与目录 `detail`（支持分卷分组）、章节正文 `chapter`（纯文本分段或图文块、支持 `prevId` / `nextId`）、源站评论读取 `comments`、长书评全文展开 `commentBody`、发表评论 `postComment`、自检 `checkConnection`。
- **脚本可用桥接工具**：内置 Cookie 会话自动维持的 HTTP GET/POST、WebView Cookie 读取、Jsoup HTML 选择器解析、URL 编解码、MD5 / SHA-256 / Base64 与 AES-GCM 正文解密工具、控制台日志；带 20 秒指令超时保护防止死循环脚本卡死。

### 写插件与开发资源
- **AI 写插件 Skill**：仓库内置标准 Skill [`skills/trireader-plugin/SKILL.md`](./skills/trireader-plugin/SKILL.md)，包含完整接口协议、JS 桥接 API、数据结构示例、注意事项与自检清单。
  - 在 WorkBuddy 等支持 Skill 的工具中使用：把 `skills/trireader-plugin/` 目录复制到用户 Skill 目录 `~/.workbuddy/skills/trireader-plugin/`，然后直接对 AI 说「帮我为 TriReader 写一个 XX 书源的插件」即可自动生成 `.js` 插件。
- **人类开发者文档**：[`docs/plugin-development.md`](./docs/plugin-development.md)（架构说明、数据路由原理、安全边界）。
- **示例脚本**：[`plugins/demo_source.js`](./plugins/demo_source.js)（离线全接口演示，与 App 内置一键安装示例一致）、[`plugins/http_example.js`](./plugins/http_example.js)（HTTP 请求与 HTML 解析骨架模板）。
- **导入方式**：编写好 `.js` 文件后，在 App「插件管理 → 导入 .js 插件」选择文件即可安装。

### 四书源与账号
- **ESJ Zone**：轻小说与原创榜单浏览、关键词搜索；支持 WebView 登录复用 Cookie 读取受限作品。
- **轻小说文库（Wenku8）**：关键词搜索、WebView 人机验证与登录 Cookie 同步、内置限流保护。注：文库8 插图卷在 WAP 接口不提供图片正文，相关章节会自动跳过。
- **绿站（Novelia）**：账号密码登录、JWT 解析与 Token 自动续期；榜单排序、连载筛选、关键词搜索；内置 SNI 桥接拦截器绕过部分网络对绿站域名的 SNI 阻断，支持直连回退与自动重试。
- **韩轻站（Leger / Novalpie）**：搜索、详情、目录与加密正文阅读（客户端签名会话密钥 + AES-GCM 解密）；支持网页登录自动提取 Token 或手动粘贴 Token。

### 本地文件与云端收藏导入
- **本地 TXT / EPUB 导入**：书架右上角「导入本地文件」支持多选导入，自动识别 UTF-8 / GBK 编码并切分章节、提取 EPUB 目录与封面，作为「本地」来源加入书架。
- **云端收藏导入**：一键拉取绿站 Novelia 收藏夹与文库8 云端书架，支持全部或勾选导入；已存在的书籍只同步元数据，**不覆盖原有阅读进度**。

### 源站评论区
- **详情页**：每本书详情页均有「源站评论」卡片。
- **阅读器**：底部菜单「评论」按钮随时查看当前源评论（本地书无源站评论自动置灰）。
- 各源规则：ESJ 本章留言、绿站作品讨论、文库8 书评（点按展开全文与回复）、韩轻本章/作品评论、JS 插件评论（插件声明 `comments` 能力时开放）。

### 书架、阅读器与性能
- **书架**：3D 书脊（预烘焙跟随焦点增量补齐，左右滑动书脊封面完整显示）、网格、列表三视图，来源筛选与实时搜索。
- **阅读器**：左右分页 5 种翻页效果 + 上下滚动，末页直接进下一章（去尾页提示）；双语/原文/译文切换、多章向后预缓存（1/2/3/5/8 章，跳过插图与已缓存章节）、整本离线缓存、书签、目录搜索、插图灯箱。
- **动效架构**：主界面四个标签常驻底层不随进入详情销毁；二级页作为覆盖栈带 230ms 滑入 / 200ms 滑出过渡返回，兼顾柔和过渡与零重排卡顿。
- **引导与更新**：首次安装 3 页横滑引导；「检查更新」支持检查 GitHub Releases、查看日志、带进度下载 APK 与调起系统安装。
- **性能选项卡**：实时帧率/慢帧与内存监测（线程数读取 `/proc` 零 STW）、三档性能预设、纹理预算与封面精度调节、一键释放缓存。
- **内容与过滤**：独立页面管理 R18 隐藏与搜索历史清理。

---

## 技术栈与项目结构

- **语言与 UI**：Kotlin 2.2.21、Jetpack Compose（BOM 2025.12.00）、Material 3、Navigation Compose 2.9.1
- **构建**：AGP 8.13.2 · JDK 21 运行 · JVM 17 字节码
- **数据与网络**：Room 2.8.5 · DataStore Preferences 1.3.0 · OkHttp 4.12 · Jsoup 1.18.3 · Rhino 1.8.0（JS 插件引擎） · kotlinx.serialization 1.9.0 · Coil 3.4.0 · Coroutines 1.10.2

代码位于 `app/src/main/java/com/triread/app/`：

| 路径 | 职责 |
|---|---|
| `data/` | 网络客户端与拦截器、四书源与本地书源适配器、本地 TXT/EPUB 解析存储、Room 数据库与设置存储 |
| `data/plugin/` | Rhino JS 插件执行器（超时保护/接口调度）、HTTP/HTML/加解密桥接与插件文件管理 |
| `domain/` | 数据模型、仓库接口与实现、书源统一接口与源站评论模型、应用更新检查与下载 |
| `ui/` | Compose 界面（书架/发现/详情/阅读器/评论/性能/插件管理与浏览/引导页/登录等）、导航覆盖栈与主题 |
| `skills/`、`plugins/` | 写插件 AI Skill 与开源示例插件脚本 |

## 构建与测试（开源贡献指南）

环境：JDK 21 + Android SDK 36。欢迎 Fork 本仓库并提交 Pull Request 或书源插件示例。

```bash
# macOS / Linux
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Windows
gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

构建正式 Release 包：

1. 在根目录创建 `keystore.properties`（配置 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`）即可启用 release 签名；未配置时生成未签名 APK。
2. 产物路径：`app/build/outputs/apk/release/`。
3. 签名密钥与密码文件均已在 `.gitignore` 排除，请勿提交到公开仓库。

单元测试共 **98 个离线 JVM 用例**，涵盖书源 HTML 解析、评论解析、JS 插件引擎全接口/超时/桥接测试、韩轻签名与 AES-GCM 解密、本地 TXT/EPUB 解析、桥接鉴权刷新、云端收藏拉取、预取规划、纹理缓存淘汰与更新版本比较，全部离线运行。

## 关联参考项目

本项目在接口契约与交互设计调研中参考了以下开源项目（仅参考接口字段、解析约定与交互思路，未复制其源码，版权归原作者所有）：

| 参考项目 | 开源协议 | 参考范围 |
|---|---|---|
| [nobYoQ/novelia](https://github.com/nobYoQ/novelia) | GPL-3.0 | 绿站 Novelia 客户端：接口路径、参数、评论数据契约与登录鉴权流程 |
| [MewX/light-novel-library_Wenku8_Android](https://github.com/MewX/light-novel-library_Wenku8_Android) | GPL-2.0 | 文库8 Android 客户端：接口约定、书架与阅读器交互参考 |
| [mikufoxxx/Wenku8_Flutter](https://github.com/mikufoxxx/Wenku8_Flutter) | GPL-2.0 | 文库8 Flutter 客户端：WAP 页面结构、目录与章节组织方式 |

此外，韩轻站（Novalpie）的接口路径、客户端签名算法与 AES-GCM 正文解密格式参考自 Leger 阅读器客户端的接口分析；JS 运行时 Rhino 采用 MPL-2.0 开源许可证。

## 开源许可与声明

- 本项目以 **GNU General Public License v3.0（GPL-3.0）** 开源发布，详见 [`LICENSE`](./LICENSE) 文件。欢迎自由使用、修改和分发源代码（需遵守 GPL-3.0 的相同方式共享条款）。
- 本应用仅作为个人阅读工具读取各书源公开页面、插件扩展接口或用户自身账号有权访问的内容，不破解验证码，不绕过付费或权限限制，不分发作品正文。内容版权归原站点与作者所有。
- 第三方插件脚本由插件作者编写与负责，请在了解来源的前提下安装使用。
