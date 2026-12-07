package com.onetoall.generation.agent;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 行搜索是工具给模型的原始输出：重叠的上下文只出现一次，超限后明确告诉模型结果被截断。
 */
class TextSearchTest {

    @Test
    void overlappingContextLinesAreReportedOnce() {
        String content = "a\nfoo1\nb\nfoo2\nc";

        TextSearch.Result result = TextSearch.scan("x.ts", content, "foo", 1, 10);

        assertThat(result.matched()).isEqualTo(2);
        assertThat(result.truncated()).isFalse();
        assertThat(result.text()).containsOnlyOnce("x.ts:3: b");
        assertThat(result.text()).contains("x.ts:2: foo1", "x.ts:4: foo2");
    }

    @Test
    void stopsAtTheLimitAndSaysSo() {
        TextSearch.Result result = TextSearch.scan("x.ts", "foo\nfoo\nfoo", "foo", 0, 2);

        assertThat(result.matched()).isEqualTo(2);
        assertThat(result.truncated()).isTrue();
        assertThat(result.text().lines()).hasSize(2);
    }
}
