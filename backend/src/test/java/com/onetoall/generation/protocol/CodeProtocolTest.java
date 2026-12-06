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
                <html><body><h1>Hi</h1></body></html>
                ```
                and a smaller block:
                ```css
                body {}
                ```
                """;

        String code = protocol.extractCode(raw, "html");

        assertThat(code).startsWith("<!doctype html>").contains("Hi").doesNotContain("```");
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
    void staticPlanIsCappedAtThreeFiles() {
        GenerationPlan plan = protocol.parsePlan("""
                {"mode":"static","files":[
                  {"path":"index.html"},
                  {"path":"style.css"},
                  {"path":"app.js"},
                  {"path":"extra.js"}
                ]}
                """);

        assertThat(plan.mode()).isEqualTo(GenerationPlan.MODE_STATIC);
        assertThat(plan.files()).hasSize(3);
    }

    @Test
    void addingAMissingIndexNeverExceedsThreeFiles() {
        GenerationPlan plan = protocol.parsePlan("""
                {"mode":"static","files":[
                  {"path":"style.css"},
                  {"path":"app.js"},
                  {"path":"extra.js"}
                ]}
                """);

        assertThat(plan.files()).hasSize(3);
        assertThat(plan.files().get(0).path()).isEqualTo("index.html");
    }

    @Test
    void vuePlanKeepsSourcePathsWithoutAddingIndex() {
        GenerationPlan plan = protocol.parsePlan("""
                {"mode":"vue","files":[
                  {"path":"src/App.vue","role":"根组件"},
                  {"path":"src/router/index.ts","role":"路由"},
                  {"path":"src/views/Home.vue","role":"首页"},
                  {"path":"package.json","role":"不该出现"}
                ]}
                """);

        assertThat(plan.vue()).isTrue();
        assertThat(plan.files()).extracting(GenerationPlan.FileSpec::path)
                .containsExactly("src/App.vue", "src/router/index.ts", "src/views/Home.vue");
    }

    @Test
    void parsePlanRejectsNonJson() {
        assertThatThrownBy(() -> protocol.parsePlan("I cannot help with that"))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("JSON");
    }
}
