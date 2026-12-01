package com.onetoall.generation.protocol;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OidDeduplicatorTest {

    @Test
    void repeatedValueGetsASuffix() {
        String html = """
                <h1 data-oid="time-1">一</h1>
                <p data-oid="time-1">二</p>
                """;

        String result = OidDeduplicator.dedupe(html);

        assertThat(result).contains("data-oid=\"time-1\"").contains("data-oid=\"time-1-2\"");
    }

    @Test
    void uniqueValuesStayUntouched() {
        String html = """
                <h1 data-oid="title-1">标题</h1>
                <button data-oid="btn-1">按钮</button>
                """;

        assertThat(OidDeduplicator.dedupe(html)).isEqualTo(html);
    }

    @Test
    void suffixSkipsValuesAlreadyInUse() {
        String html = """
                <div data-oid="a">1</div>
                <div data-oid="a-2">2</div>
                <div data-oid="a">3</div>
                """;

        String result = OidDeduplicator.dedupe(html);

        assertThat(result).contains("data-oid=\"a\"").contains("data-oid=\"a-2\"")
                .contains("data-oid=\"a-3\"");
        assertThat(result.split("data-oid=\"a\"", -1)).hasSize(2);
    }

    @Test
    void htmlWithoutOidsIsReturnedAsIs() {
        String html = "<html><body><p>你好</p></body></html>";

        assertThat(OidDeduplicator.dedupe(html)).isEqualTo(html);
    }

    @Test
    void oidSelectorsInsideScriptsAreNotRenamed() {
        String html = """
                <div data-oid="time-1">1</div>
                <div data-oid="time-1">2</div>
                <script>document.querySelector('[data-oid="time-1"]');</script>
                """;

        String result = OidDeduplicator.dedupe(html);

        assertThat(result).contains("<div data-oid=\"time-1\">1</div>")
                .contains("<div data-oid=\"time-1-2\">2</div>")
                .contains("document.querySelector('[data-oid=\"time-1\"]')");
    }

    @Test
    void styleBlocksAreLeftAlone() {
        String html = """
                <style>[data-oid="a"] { color: red; }</style>
                <i data-oid="a">1</i><i data-oid="a">2</i>
                """;

        String result = OidDeduplicator.dedupe(html);

        assertThat(result).contains("[data-oid=\"a\"] { color: red; }")
                .contains("<i data-oid=\"a-2\">2</i>");
    }

    @Test
    void singleQuotedAttributesAreHandled() {
        String html = "<i data-oid='x'>1</i><i data-oid='x'>2</i>";

        assertThat(OidDeduplicator.dedupe(html)).isEqualTo("<i data-oid='x'>1</i><i data-oid='x-2'>2</i>");
    }
}
