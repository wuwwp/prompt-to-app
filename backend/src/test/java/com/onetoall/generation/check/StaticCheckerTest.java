package com.onetoall.generation.check;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class StaticCheckerTest {

    private final StaticChecker checker = new StaticChecker();

    @Test
    void acceptsACompletePage() {
        Map<String, String> files = validFiles();

        assertThat(checker.checkAll(files)).isEmpty();
    }

    @Test
    void rejectsDuplicateOid() {
        String html = page("""
                <h1 data-oid="title-1">待办</h1>
                <p data-oid="title-1">重复</p>
                <button data-oid="btn-1">添加</button>
                """);

        List<String> errors = checker.checkFile("index.html", html);

        assertThat(errors).anyMatch(error -> error.contains("重复的 data-oid"));
    }

    @Test
    void rejectsUnknownExternalHost() {
        String html = page("""
                <h1 data-oid="title-1">待办</h1>
                <p data-oid="hint-1">提示</p>
                <button data-oid="btn-1">添加</button>
                <script src="https://evil.example.com/x.js"></script>
                """);

        List<String> errors = checker.checkFile("index.html", html);

        assertThat(errors).anyMatch(error -> error.contains("未授权的外部资源"));
    }

    @Test
    void rejectsMissingLocalReference() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", page("""
                <h1 data-oid="title-1">待办</h1>
                <p data-oid="hint-1">提示</p>
                <button data-oid="btn-1">添加</button>
                <link rel="stylesheet" href="missing.css">
                """));

        List<String> errors = checker.checkAll(files);

        assertThat(errors).anyMatch(error -> error.contains("清单之外的文件：missing.css"));
    }

    @Test
    void rejectsUnbalancedJavaScript() {
        List<String> errors = checker.checkFile("app.js", "function run() { if (true) { return 1; }");

        assertThat(errors).anyMatch(error -> error.contains("括号不配对"));
    }

    @Test
    void ignoresBracesInsideStringsAndComments() {
        String js = """
                const text = "}{";
                // a comment with }
                const tpl = `value ${text}`;
                function run() { return text; }
                """;

        assertThat(checker.checkFile("app.js", js)).isEmpty();
    }

    @Test
    void rejectsPlaceholderContent() {
        assertThat(checker.checkFile("style.css", "body { color: red; } /* TODO */"))
                .anyMatch(error -> error.contains("占位内容"));
    }

    @Test
    void allowsNormalCopyThatMentionsEllipsis() {
        assertThat(checker.checkFile("app.js", "const hint = '点击省略号展开更多内容';")).isEmpty();
    }

    @Test
    void rejectsReferenceOutsideThePlan() {
        String html = page("""
                <h1 data-oid="title-1">待办</h1>
                <p data-oid="hint-1">提示</p>
                <button data-oid="btn-1">添加</button>
                <link rel="stylesheet" href="style.css">
                """);

        assertThat(checker.checkReferences("index.html", html, Set.of("index.html")))
                .anyMatch(error -> error.contains("清单之外的文件：style.css"));
        assertThat(checker.checkReferences("index.html", html, Set.of("index.html", "style.css")))
                .isEmpty();
    }

    @Test
    void oidSelectorsInsideScriptsDoNotCountAsDuplicates() {
        String html = page("""
                <h1 data-oid="time-1">时钟</h1>
                <p data-oid="date-1">日期</p>
                <span data-oid="weekday-1">星期</span>
                <script>
                  document.querySelector('[data-oid="time-1"]').textContent = '12:00';
                  document.querySelector('[data-oid="date-1"]').textContent = '1月1日';
                </script>
                """);

        assertThat(checker.checkFile("index.html", html)).isEmpty();
    }

    @Test
    void scriptReferencingMissingIdIsReported() {
        String html = page("""
                <h1 data-oid="title-1">时钟</h1>
                <p data-oid="hint-1">提示</p>
                <button data-oid="btn-1">按钮</button>
                <script>document.getElementById('clock').textContent = '12:00';</script>
                """);

        assertThat(checker.checkFile("index.html", html))
                .anyMatch(error -> error.contains("不存在的元素 id：clock"));
    }

    @Test
    void scriptReferencingExistingIdPasses() {
        String html = page("""
                <h1 data-oid="title-1" id="clock">时钟</h1>
                <p data-oid="hint-1">提示</p>
                <button data-oid="btn-1">按钮</button>
                <script>document.getElementById('clock').textContent = '12:00';</script>
                """);

        assertThat(checker.checkFile("index.html", html)).isEmpty();
    }

    @Test
    void rootRequiresOidSoTheBackgroundIsClickable() {
        String html = page("<h1 data-oid=\"title-1\">待办</h1>");

        assertThat(checker.checkRoot("index.html", html))
                .anyMatch(error -> error.contains("<body> 缺少 data-oid"));
    }

    @Test
    void rootWithOidPasses() {
        String html = page("<h1 data-oid=\"title-1\">待办</h1>")
                .replace("<body>", "<body data-oid=\"page-1\">");

        assertThat(checker.checkRoot("index.html", html)).isEmpty();
    }

    @Test
    void rootCheckIgnoresNonHtmlFiles() {
        assertThat(checker.checkRoot("style.css", "body { margin: 0; }")).isEmpty();
    }

    private Map<String, String> validFiles() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", page("""
                <h1 data-oid="title-1">待办</h1>
                <p data-oid="hint-1">今天要做什么？</p>
                <button data-oid="btn-1">添加</button>
                <link rel="stylesheet" href="style.css">
                <script src="app.js"></script>
                """));
        files.put("style.css", "body { margin: 0; }\n.title { color: #171411; }");
        files.put("app.js", "function add() { return 1; }\nadd();");
        return files;
    }

    private String page(String body) {
        return """
                <!doctype html>
                <html lang="zh-CN">
                <head><meta charset="utf-8"><title>待办</title></head>
                <body>
                %s
                </body>
                </html>
                """.formatted(body);
    }
}
