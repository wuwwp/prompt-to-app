package com.onetoall.generation.protocol;

import com.onetoall.common.exception.GenerationException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeProtocolTest {

    private final CodeProtocol protocol = new CodeProtocol(new ObjectMapper());

    @Test
    void extractCodeKeepsTheLargestFencedBlock() {
        String raw = """
                Here is the file:
                ```html
                <!doctype html>
                <html><body><h1 data-oid="title-1">Hi</h1></body></html>
                ```
                and a smaller block:
                ```css
                body {}
                ```
                """;

        String code = protocol.extractCode(raw, "html");

        assertThat(code).startsWith("<!doctype html>").contains("title-1").doesNotContain("```");
    }

    @Test
    void extractCodeDropsProseBeforeDoctype() {
        String raw = "好的，下面是完整页面：\n<!doctype html>\n<html><body></body></html>";

        String code = protocol.extractCode(raw, "html");

        assertThat(code).startsWith("<!doctype html>");
    }

    @Test
    void parsePlanSkipsUnsafePathsAndKeepsIndexFirst() {
        String raw = """
                ```json
                {"files":[
                  {"path":"../evil.js","role":"x"},
                  {"path":"/abs.css","role":"x"},
                  {"path":"style.css","role":"样式"},
                  {"path":"style.css","role":"重复"},
                  {"path":"index.html","role":"页面"}
                ]}
                ```
                """;

        GenerationPlan plan = protocol.parsePlan(raw);

        assertThat(plan.files()).extracting(GenerationPlan.FileSpec::path)
                .containsExactly("index.html", "style.css");
    }

    @Test
    void parsePlanAddsIndexWhenMissing() {
        GenerationPlan plan = protocol.parsePlan("{\"files\":[{\"path\":\"style.css\"}]}");

        assertThat(plan.files().get(0).path()).isEqualTo("index.html");
        assertThat(plan.files()).hasSize(2);
    }

    @Test
    void parsePlanRejectsNonJson() {
        assertThatThrownBy(() -> protocol.parsePlan("I cannot help with that"))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("JSON");
    }

    @Test
    void parsePatchReadsElementAndStyles() {
        String raw = """
                好的：
                ```json
                {"element":"<h1 data-oid=\\"title-1\\">新标题</h1>",
                 "styles":[{"id":"css-1","content":".title { color: red; }"}]}
                ```
                """;

        var patch = protocol.parsePatch(raw);

        assertThat(patch.element()).isEqualTo("<h1 data-oid=\"title-1\">新标题</h1>");
        assertThat(patch.styles()).hasSize(1);
        assertThat(patch.styles().get(0).id()).isEqualTo("css-1");
    }

    @Test
    void parsePatchAcceptsHtmlKeyAndMissingStyles() {
        var patch = protocol.parsePatch("{\"html\":\"<p data-oid=\\\"p-1\\\">hi</p>\"}");

        assertThat(patch.element()).contains("p-1");
        assertThat(patch.styles()).isEmpty();
        assertThat(patch.scripts()).isEmpty();
    }

    @Test
    void parsePatchReadsScriptReplacements() {
        String raw = """
                {"element":"<h1 data-oid=\\"title-1\\">新标题</h1>",
                 "scripts":[{"path":"app.js","oldContent":"const t = \\"旧\\";","newContent":"const t = \\"新\\";"},
                            {"path":"app.js","old":"a();","new":"b();"}]}
                """;

        var patch = protocol.parsePatch(raw);

        assertThat(patch.scripts()).hasSize(2);
        assertThat(patch.scripts().get(0).path()).isEqualTo("app.js");
        assertThat(patch.scripts().get(0).oldContent()).contains("旧");
        assertThat(patch.scripts().get(1).oldContent()).isEqualTo("a();");
        assertThat(patch.scripts().get(1).newContent()).isEqualTo("b();");
    }

    @Test
    void parsePatchAcceptsScriptOnlyChange() {
        var patch = protocol.parsePatch(
                "{\"scripts\":[{\"path\":\"app.js\",\"oldContent\":\"a\",\"newContent\":\"b\"}]}");

        assertThat(patch.element()).isEmpty();
        assertThat(patch.scripts()).hasSize(1);
    }

    @Test
    void parsePatchRejectsAnEmptyResult() {
        assertThatThrownBy(() -> protocol.parsePatch("{\"styles\":[]}"))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("没有任何内容");
    }
}
