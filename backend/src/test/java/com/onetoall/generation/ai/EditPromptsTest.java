package com.onetoall.generation.ai;

import com.onetoall.generation.edit.ElementRange;
import com.onetoall.generation.edit.ScriptContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EditPromptsTest {

    @Test
    void systemPromptDeclaresTheScriptReplacementContract() {
        assertThat(EditPrompts.SYSTEM)
                .contains("\"scripts\"")
                .contains("oldContent")
                .contains("逐字复制")
                .contains("唯一");
    }

    @Test
    void userPromptIncludesTheRelatedScript() {
        String html = "<h1 data-oid=\"title-1\">旧标题</h1>";
        ElementRange element = new ElementRange("title-1", "index.html", "h1",
                0, html.length(), "", List.of());
        String script = "const text = '旧标题';\n";

        String prompt = EditPrompts.user("标题改成新标题", element, html, List.of(),
                Map.of("index.html", html, "app.js", script),
                List.of(new ScriptContext.Snippet("app.js", script, true, false)),
                List.of());

        assertThat(prompt)
                .contains("相关脚本")
                .contains("通过 data-oid 关联")
                .contains("const text = '旧标题';");
    }
}
