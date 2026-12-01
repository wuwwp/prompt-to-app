package com.onetoall.generation.edit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DataOidIndexTest {

    private static final String HTML = """
            <!doctype html>
            <html>
            <head><title>页面</title></head>
            <body>
              <main data-oid="main-1" class="layout">
                <h1 data-oid="title-1" class="title">标题</h1>
                <input data-oid="input-1" type="text">
                <section><div data-oid="box-1"><span>内层</span></div></section>
              </main>
              <script>var html = "<div data-oid='fake-1'></div>";</script>
            </body>
            </html>
            """;

    @Test
    void findsEveryElementAndSkipsScriptContent() {
        List<ElementRange> elements = DataOidIndex.parse("index.html", HTML);

        assertThat(elements).extracting(ElementRange::oid)
                .containsExactly("main-1", "title-1", "input-1", "box-1");
    }

    @Test
    void fragmentCoversTheWholeElement() {
        ElementRange title = find("title-1");

        assertThat(title.fragment(HTML)).isEqualTo("<h1 data-oid=\"title-1\" class=\"title\">标题</h1>");
    }

    @Test
    void nestedElementsShareTheOuterRange() {
        ElementRange main = find("main-1");
        ElementRange box = find("box-1");

        assertThat(main.fragment(HTML)).startsWith("<main").endsWith("</main>");
        assertThat(box.fragment(HTML)).isEqualTo("<div data-oid=\"box-1\"><span>内层</span></div>");
        assertThat(box.start()).isGreaterThan(main.start());
        assertThat(box.end()).isLessThan(main.end());
    }

    @Test
    void voidElementEndsAtItsOpeningTag() {
        ElementRange input = find("input-1");

        assertThat(input.fragment(HTML)).isEqualTo("<input data-oid=\"input-1\" type=\"text\">");
    }

    @Test
    void attributesAreParsedForStyleMatching() {
        ElementRange main = find("main-1");

        assertThat(main.tag()).isEqualTo("main");
        assertThat(main.classes()).containsExactly("layout");
        assertThat(main.id()).isEmpty();
    }

    @Test
    void missingOidReturnsNull() {
        assertThat(DataOidIndex.find(Map.of("index.html", HTML), "nope-1")).isNull();
    }

    private ElementRange find(String oid) {
        ElementRange element = DataOidIndex.find(Map.of("index.html", HTML), oid);
        assertThat(element).isNotNull();
        return element;
    }
}
