# TriReader 插件开发指南

TriReader 是开源的轻小说阅读器，从 **1.2.0** 起内置 JavaScript 书源插件系统，并向第三方插件开放**全部书源接口**。

## 一、架构概览

- **运行时**：Rhino 1.8.0（`org.mozilla:rhino:1.8.0`），采用解释模式（`optimizationLevel = -1`）在后台 `Dispatchers.IO` 协程执行 JS。
- **接口映射**：插件脚本实现 `search` / `browse` / `detail` / `chapter` / `comments` / `commentBody` / `postComment` 等标准函数。宿主通过 `data/plugin/JsPluginRunner.kt` 在独立的 Rhino `Context` 中加载执行，利用 Rhino `JSON.stringify` 将 JS 对象标准化为 JSON 后交由 `PluginDataMapper` 转为宿主模型。
- **统一来源分发**：所有插件书籍统一以 `SourceId.PLUGIN` 接入宿主，`BookKey.canonical` 编码为 `plugin:<插件ID>/<书籍ID>`，`provider` 字段保存插件 ID。因此插件书籍与内置书源共享同一套书架存储、详情页、阅读器、章节缓存、多章预缓存、书签进度与评论区，无需为插件单独建库或做兼容。
- **超时与故障隔离**：每个插件有独立执行锁与 20 秒指令超时保护（死循环会被强制中止）；导入插件时先解析元数据校验 `id` 与 `name` 合法性，不通过不会写入插件目录。
- **网络桥接**：`data/plugin/DefaultPluginBridge.kt` 基于 OkHttp，内置内存 `CookieJar` 自动维持登录会话；支持传入自定义请求头、读取系统 WebView Cookie 辅助复用登录态。

## 二、插件入口与使用

1. 打开 App「我的 → 常规设置 → 插件」（或「我的 → 常规设置 → 数据与排查 → 插件」）。
2. 点击「安装示例插件」可一键安装内置离线示例源（`assets/plugins/demo_source.js`），点「搜索此书源」立即体验插件链路。
3. 点击「导入 .js 插件」从手机存储选择第三方或自己编写的 `.js` 脚本。
4. 在列表中可启用/停用插件、查看插件能力标签（榜单/评论/发评）或卸载插件。

## 三、如何编写一个插件

完整接口签名、参数和返回结构见面向 AI 与开发者的编写规范：

- 仓库内 Skill 文档：`skills/trireader-plugin/SKILL.md`
- 仓库示例脚本：`plugins/demo_source.js`（离线全接口演示）、`plugins/http_example.js`（HTTP + HTML/JSON 解析骨架）

如果你使用 WorkBuddy 等支持 Skill 的 AI 工具，可以把 `skills/trireader-plugin/` 目录复制到 `~/.workbuddy/skills/` 下，然后直接对 AI 说「帮我为 TriReader 写一个某某书源的插件」，AI 会按 Skill 中的接口契约与桥接 API 自动生成插件脚本。

### 编写步骤简述

1. 探测目标站真实接口（JSON API 优先，其次 HTML 页面）获取样本。
2. 声明 `plugin` 元数据与 `capabilities` 能力开关。
3. 实现 `search`（或 `browse`）、`detail`、`chapter` 三个核心接口；按需实现 `comments` 等评论接口。
4. 通过「插件管理 → 导入 .js 插件」导入测试，错误详情可在「错误排查与日志」中查看 Tag 为 `Plugin` 的日志。

## 四、安全声明与边界

- JS 插件在宿主进程内运行，拥有调用 `http` 网络桥接的能力，**请只安装自己信任来源的插件脚本**。
- 插件仅用于扩展阅读器的书源接口，请勿用于绕过付费、侵犯版权或违反源站服务条款的用途。
