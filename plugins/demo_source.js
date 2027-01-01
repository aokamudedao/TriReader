// TriReader 内置示例插件（离线演示全部插件接口）
var plugin = {
    id: "demo_offline",
    name: "插件示例源（离线）",
    version: "1.0.0",
    author: "TriReader",
    description: "演示插件搜索、榜单、详情、正文与评论接口的本地示例源",
    baseUrl: "https://github.com/aokamudedao/TriReader",
    capabilities: {
        browse: true,
        comments: true,
        postComment: true,
        login: false
    }
};

var BOOKS = [
    {
        bookId: "1001",
        title: "星际图书馆漫游指南（插件示例）",
        author: "TriReader 插件组",
        description: "这是一本用于验证第三方插件接入的离线示例书。它完整演示了搜索、目录与正文返回格式。",
        tags: ["科幻", "示例", "插件"],
        wordCount: 52000,
        chapters: [
            { id: "c1", title: "第一章 星辰坐标" },
            { id: "c2", title: "第二章 跃迁引擎" },
            { id: "c3", title: "第三章 光年之外" }
        ]
    },
    {
        bookId: "1002",
        title: "剑与魔法的插件测试",
        author: "开放接口实验室",
        description: "第二本示例书籍，用来测试插件列表渲染、详情页路由与源站评论区绑定。",
        tags: ["奇幻", "冒险", "插件"],
        wordCount: 38000,
        chapters: [
            { id: "c1", title: "第一章 初入公会" },
            { id: "c2", title: "第二章 魔力回响" }
        ]
    }
];

function findBook(bookId) {
    for (var i = 0; i < BOOKS.length; i++) {
        if (BOOKS[i].bookId === String(bookId)) return BOOKS[i];
    }
    return BOOKS[0];
}

function browse(page, filtersJson) {
    return { items: BOOKS, hasMore: false };
}

function search(query, page, filtersJson) {
    if (!query) return { items: BOOKS, hasMore: false };
    var out = [];
    for (var i = 0; i < BOOKS.length; i++) {
        if (BOOKS[i].title.indexOf(query) >= 0 || BOOKS[i].author.indexOf(query) >= 0) out.push(BOOKS[i]);
    }
    return { items: out, hasMore: false };
}

function detail(bookId, filtersJson) {
    var b = findBook(bookId);
    return {
        title: b.title,
        author: b.author,
        description: b.description,
        tags: b.tags,
        wordCount: b.wordCount,
        sourceUrl: "https://github.com/aokamudedao/TriReader",
        chapters: b.chapters
    };
}

function chapter(bookId, chapterId) {
    var b = findBook(bookId);
    var idx = 0;
    for (var i = 0; i < b.chapters.length; i++) {
        if (b.chapters[i].id === String(chapterId)) idx = i;
    }
    var prevId = idx > 0 ? b.chapters[idx - 1].id : "";
    var nextId = idx < b.chapters.length - 1 ? b.chapters[idx + 1].id : "";
    var lines = [
        "这是由 JS 插件实时返回的正文段落（第 " + (idx + 1) + " 节）。",
        "TriReader 已将搜索、详情、目录、正文与评论接口完整开放给第三方脚本插件。",
        "开源开发者只需编写一个 .js 文件，实现标准函数接口，即可为本书籍源接入完整阅读与评论体验。",
        "本章结束，继续向后翻页可直接进入下一章。"
    ];
    return {
        title: b.chapters[idx].title,
        content: lines.join("\n"),
        prevId: prevId,
        nextId: nextId
    };
}

function comments(bookId, chapterId, page) {
    return {
        items: [
            { id: "cm1", author: "开源爱好者", content: "插件接口已经全部打通，写得非常顺手！", createdAt: "2027-01-01", floor: "#1", replyCount: 0 },
            { id: "cm2", author: "书源作者", content: "欢迎根据仓库内的写插件 Skill 制作并分享自己的书源。", createdAt: "2027-01-01", floor: "#2", replyCount: 0 }
        ],
        total: 2,
        hasMore: false
    };
}

function commentBody(bookId, commentId) {
    return "这是评论 " + commentId + " 的展开全文。";
}

function postComment(bookId, chapterId, content, rootId) {
    return { success: true };
}

function checkConnection() {
    return { ok: true, message: "本地离线插件运行正常" };
}
