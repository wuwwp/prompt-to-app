package com.onetoall.generation.edit;

import com.onetoall.common.exception.GenerationException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ElementPatchApplierTest {

    private static final String HTML = """
            <!doctype html>
            <html>
            <head><link rel="stylesheet" href="style.css"></head>
            <body>
              <h1 data-oid="title-1" class="title">旧标题</h1>
              <p data-oid="hint-1">提示</p>
              <button data-oid="btn-1">确定</button>
            </body>
            </html>
            """;

    private static final String CSS = """
            .title { color: #333; }
            .hint { color: #999; }
            """;

    private Map<String, String> files() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", HTML);
        files.put("style.css", CSS);
        return files;
    }

    private ElementRange title() {
        return DataOidIndex.find(files(), "title-1");
    }

    @Test
    void replacesOnlyTheSelectedElement() {
        ElementPatch patch = new ElementPatch(
                "<h1 data-oid=\"title-1\" class=\"title\">新标题</h1>", List.of());

        ElementPatchApplier.Applied applied =
                ElementPatchApplier.apply(files(), title(), patch, List.of());

        assertThat(applied.changedFiles()).containsExactly("index.html");
        assertThat(applied.files().get("index.html"))
                .contains("新标题")
                .contains("<p data-oid=\"hint-1\">提示</p>")
                .doesNotContain("旧标题");
        assertThat(applied.files().get("style.css")).isEqualTo(CSS);
    }

    @Test
    void replacesTheReferencedStyleRule() {
        List<CssRule> rules = StyleRules.forElement(files(), title(), 10);
        ElementPatch patch = new ElementPatch(
                "<h1 data-oid=\"title-1\" class=\"title\">旧标题</h1>",
                List.of(new ElementPatch.StylePatch(rules.get(0).id(),
                        ".title { color: #8b5a2b; }")));

        ElementPatchApplier.Applied applied =
                ElementPatchApplier.apply(files(), title(), patch, rules);

        assertThat(applied.changedFiles()).containsExactly("style.css");
        assertThat(applied.files().get("style.css"))
                .contains(".title { color: #8b5a2b; }")
                .contains(".hint { color: #999; }");
    }

    @Test
    void fragmentWithoutTheOidIsRejected() {
        ElementPatch patch = new ElementPatch("<h1 class=\"title\">新标题</h1>", List.of());

        assertThatThrownBy(() -> ElementPatchApplier.apply(files(), title(), patch, List.of()))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("data-oid");
    }

    @Test
    void unknownStyleIdIsRejected() {
        ElementPatch patch = new ElementPatch(
                "<h1 data-oid=\"title-1\" class=\"title\">新标题</h1>",
                List.of(new ElementPatch.StylePatch("css-9", ".title { color: red; }")));

        assertThatThrownBy(() -> ElementPatchApplier.apply(files(), title(), patch, List.of()))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("css-9");
    }

    @Test
    void unchangedContentIsRejected() {
        ElementPatch patch = new ElementPatch(
                "<h1 data-oid=\"title-1\" class=\"title\">旧标题</h1>", List.of());

        assertThatThrownBy(() -> ElementPatchApplier.apply(files(), title(), patch, List.of()))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("没有变化");
    }
}
