// HTTP + JSON / HTML 书源插件骨架模板（将 BASE 与解析规则替换为目标站点即可）
var plugin = {
    id: "http_template",
    name: "HTTP 接口模板源",
    version: "1.0.0",
    author: "TriReader Community",
    description: "演示如何使用 http.get 请求与 html 选择器解析网页书源",
    baseUrl: "https://example.com",
    capabilities: {
        browse: false,
        comments: false,
        postComment: false
    }
};

function search(query, page, filtersJson) {
    // 示例：把 example.com 替换为目标搜索接口并核对真实 JSON 字段
    var url = plugin.baseUrl + "/search?q=" + util.urlEncode(query) + "&page=" + (page + 1);
    var res = http.get(url, "{\"Accept\":\"text/html,application/json\"}");
    if (!res.ok) throw new Error("搜索失败 HTTP " + res.code);

    var items = [];
    // 若返回 JSON 可用 JSON.parse(res.body)；以下为 HTML 列表解析示例：
    var links = html.allAttr(res.body, "a.book-link", "href");
    var titles = html.allText(res.body, "a.book-link");
    for (var i = 0; i < links.length; i++) {
        items.push({
            bookId: links[i],          // 直接保存相对/完整链接作为章节定位标识（内部也可任意字符串）
            title: titles[i] || "未命名作品",
            author: "",
            description: ""
        });
    }
    return { items: items, hasMore: items.length >= 10 };
}

function detail(bookId, filtersJson) {
    var url = bookId.indexOf("http") === 0 ? bookId : plugin.baseUrl + bookId;
    var res = http.get(url);
    var chapters = [];
    var cLinks = html.allAttr(res.body, "div.list a.chapter", "href");
    var cTitles = html.allText(res.body, "div.list a.chapter");
    for (var i = 0; i < cLinks.length; i++) {
        chapters.push({ id: cLinks[i], title: cTitles[i] || ("第 " + (i + 1) + " 章") });
    }
    return {
        title: html.text(res.body, "h1.book-title") || "作品",
        author: html.text(res.body, "span.author"),
        description: html.clean(html.attr(res.body, "meta[name=description]", "content") || ""),
        sourceUrl: url,
        chapters: chapters
    };
}

function chapter(bookId, chapterId) {
    var url = chapterId.indexOf("http") === 0 ? chapterId : plugin.baseUrl + chapterId;
    var res = http.get(url);
    var texts = html.allText(res.body, "div.content p");
    var content = texts.join("\n");
    if (!content) content = html.text(res.body, "div.content");
    return { title: html.text(res.body, "h1"), content: content };
}
