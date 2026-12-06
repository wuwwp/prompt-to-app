package com.onetoall.generation.agent;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EditWorkspaceTest {

    private EditWorkspace workspace() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "<h1 class=\"title\">旧标题</h1>\n<p>说明</p>");
        files.put("app.js", "const text = \"旧标题\";");
        return new EditWorkspace(files);
    }

    @Test
    void readsWritesAndListsFiles() {
        EditWorkspace workspace = workspace();

        assertThat(workspace.list(null)).contains("index.html").contains("app.js");
        assertThat(workspace.read("index.html")).contains("旧标题");

        assertThat(workspace.write("style.css", ".title { color: red; }")).contains("已写入");
        assertThat(workspace.files().get("style.css")).contains("color: red");
        assertThat(workspace.changedFiles()).containsExactly("style.css");
    }

    /**
     * 模型改文件时不该顺手改依赖：@deps/ 只用于查真实 API，写操作直接拒绝。
     */
    @Test
    void dependencyDeclarationsAreReadOnly() {
        EditWorkspace workspace = new EditWorkspace(new LinkedHashMap<>(),
                com.onetoall.config.AppProperties.Edit.defaults(12, 120),
                new DependencyDocs(java.nio.file.Path.of("target", "no-deps"), 40_000, 20, 2));

        assertThat(workspace.write("@deps/@arco-design/web-vue/es/index.d.ts", "export {}"))
                .contains("只读");
        assertThat(workspace.replace("@deps/@arco-design/web-vue/es/index.d.ts", "a", "b"))
                .contains("只读");
    }

    @Test
    void dependencyLookupSaysSoWhenTheProjectHasNoDependencies() {
        EditWorkspace workspace = new EditWorkspace(new LinkedHashMap<>());

        assertThat(workspace.read("@deps/@arco-design/web-vue/es/index.d.ts"))
                .contains("没有可查的依赖声明");
    }

    @Test
    void replacesOnlyWhenTheSearchIsUnique() {
        EditWorkspace workspace = workspace();

        assertThat(workspace.replace("app.js", "const text = \"旧标题\";",
                "const text = \"新标题\";")).contains("已替换");
        assertThat(workspace.files().get("app.js")).contains("新标题");
        assertThat(workspace.changedFiles()).containsExactly("app.js");
    }

    @Test
    void batchWriteKeepsValidFilesAndReportsTheInvalidOne() {
        EditWorkspace workspace = workspace();

        String result = workspace.writeAll(java.util.List.of(
                new EditAction.FileWrite("src/a.vue", "<template/>"),
                new EditAction.FileWrite("../escape.vue", "x"),
                new EditAction.FileWrite("src/b.vue", "<template />")));

        assertThat(result).contains("2 / 3").contains("src/a.vue").contains("路径不合法");
        assertThat(workspace.files()).containsKeys("src/a.vue", "src/b.vue");
        assertThat(workspace.changedFiles()).containsExactly("src/a.vue", "src/b.vue");
    }

    @Test
    void rejectsMissingOrRepeatedSearch() {
        EditWorkspace workspace = workspace();

        assertThat(workspace.replace("app.js", "不存在", "x")).contains("找不到");

        workspace.write("app.js", "a();\na();");
        assertThat(workspace.replace("app.js", "a();", "b();")).contains("出现多次");
        assertThat(workspace.files().get("app.js")).isEqualTo("a();\na();");
    }

    @Test
    void rejectsPathsOutsideTheApp() {
        EditWorkspace workspace = workspace();

        assertThat(workspace.read("../other/index.html")).contains("路径不合法");
        assertThat(workspace.write("/etc/passwd", "x")).contains("路径不合法");
        assertThat(workspace.list("..")).contains("目录不合法");
        assertThat(workspace.changedFiles()).isEmpty();
    }

    @Test
    void rejectsDeepTraversalAndOversizedWrites() {
        EditWorkspace workspace = workspace();

        assertThat(workspace.write("assets/../../x.css", "x")).contains("路径不合法");
        assertThat(workspace.write("index.html", "x".repeat(200_000 + 1)))
                .contains("文件过大");
        assertThat(workspace.replace("index.html", "旧标题", "x".repeat(
                200_000 + 1))).contains("替换内容过大");
        assertThat(workspace.changedFiles()).isEmpty();
    }

    @Test
    void searchesAcrossFilesWithLineNumbers() {
        EditWorkspace workspace = workspace();

        String hits = workspace.search(null, null, "旧标题");

        assertThat(hits).contains("index.html:1:").contains("app.js:1:");
    }

    @Test
    void searchReturnsVerbatimContextAroundHits() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("style.css", "\n".repeat(50)
                + ".btn {\n  color: blue;\n  background: red;\n}");
        EditWorkspace workspace = new EditWorkspace(files);

        String hits = workspace.search("style.css", null, "background");

        assertThat(hits)
                .contains("style.css:51: .btn {")
                .contains("style.css:52:   color: blue;")
                .contains("style.css:53:   background: red;");
    }
}
