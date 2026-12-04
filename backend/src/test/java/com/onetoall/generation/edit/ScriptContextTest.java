package com.onetoall.generation.edit;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ScriptContextTest {

    @Test
    void prefersScriptsThatReferenceTheOid() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "<h1 data-oid=\"title-1\">旧标题</h1>");
        files.put("app.js", "document.querySelector('[data-oid=\"title-1\"]');");
        files.put("other.js", "console.log('无关');");
        files.put("style.css", "[data-oid=\"title-1\"] { color: red; }");

        List<ScriptContext.Snippet> snippets = ScriptContext.collect(files, "title-1");

        assertThat(snippets).hasSize(1);
        assertThat(snippets.get(0).path()).isEqualTo("app.js");
        assertThat(snippets.get(0).related()).isTrue();
    }

    @Test
    void fallsBackToAllScriptsWhenNothingReferencesTheOid() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("app.js", "document.querySelector('#title');");
        files.put("style.css", ".a { color: red; }");

        List<ScriptContext.Snippet> snippets = ScriptContext.collect(files, "title-1");

        assertThat(snippets).hasSize(1);
        assertThat(snippets.get(0).path()).isEqualTo("app.js");
        assertThat(snippets.get(0).related()).isFalse();
    }

    @Test
    void truncatesLongFilesAroundTheMarker() {
        Map<String, String> files = new LinkedHashMap<>();
        String filler = "x".repeat(20_000);
        files.put("app.js", filler + "document.querySelector('[data-oid=\"title-1\"]');" + filler);

        List<ScriptContext.Snippet> snippets = ScriptContext.collect(files, "title-1");

        assertThat(snippets).hasSize(1);
        assertThat(snippets.get(0).truncated()).isTrue();
        assertThat(snippets.get(0).content())
                .contains("data-oid")
                .contains("前面省略")
                .contains("后面省略");
    }
}
