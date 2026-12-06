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
    void rejectsUnknownExternalHost() {
        String html = page("""
                <h1>待办</h1>
                <p>提示</p>
                <button>添加</button>
                <script src="https://evil.example.com/x.js"></script>
                """);

        List<String> errors = checker.checkFile("index.html", html);

        assertThat(errors).anyMatch(error -> error.contains("未授权的外部资源"));
    }

    @Test
    void rejectsMissingLocalReference() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", page("""
                <h1>待办</h1>
                <p>提示</p>
                <button>添加</button>
                <link rel="stylesheet" href="missing.css">
                """));

        List<String> errors = checker.checkAll(files);

        assertThat(errors).anyMatch(error -> error.contains("清单之外的文件：missing.css"));
    }

    @Test
    void leavesSyntaxProblemsToTheBrowser() {
        // 语法错误由运行检查发现，静态检查不再重复做括号配对
        assertThat(checker.checkFile("app.js",
                "function run() { if (true) { return 1; }")).isEmpty();
    }

    @Test
    void allowsNormalCopyThatMentionsEllipsis() {
        assertThat(checker.checkFile("app.js", "const hint = '点击省略号展开更多内容';")).isEmpty();
    }

    @Test
    void rejectsExternalCssImageUrls() {
        String css = ".hero { background-image: url(https://evil.example/a.png); }";
        List<String> errors = checker.checkReferences("style.css", css, Set.of("style.css"));

        assertThat(errors).anyMatch(error -> error.contains("外部图片或资源"));
    }

    @Test
    void allowsInlineDataUriImages() {
        String css = ".hero { background-image: url(\"data:image/svg+xml;base64,AAAA\"); }";
        assertThat(checker.checkReferences("style.css", css, Set.of("style.css"))).isEmpty();
    }

    @Test
    void rejectsReferenceOutsideThePlan() {
        String html = page("""
                <h1>待办</h1>
                <p>提示</p>
                <button>添加</button>
                <link rel="stylesheet" href="style.css">
                """);

        assertThat(checker.checkReferences("index.html", html, Set.of("index.html")))
                .anyMatch(error -> error.contains("清单之外的文件：style.css"));
        assertThat(checker.checkReferences("index.html", html, Set.of("index.html", "style.css")))
                .isEmpty();
    }

    @Test
    void scriptReferencingExistingIdPasses() {
        String html = page("""
                <h1 id="clock">时钟</h1>
                <p>提示</p>
                <button>按钮</button>
                <script>document.getElementById('clock').textContent = '12:00';</script>
                """);

        assertThat(checker.checkFile("index.html", html)).isEmpty();
    }

    private Map<String, String> validFiles() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", page("""
                <h1>待办</h1>
                <p>今天要做什么？</p>
                <button>添加</button>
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
