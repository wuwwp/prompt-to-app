package com.onetoall.generation.edit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StyleRulesTest {

    private static final String CSS = """
            .layout { display: grid; }
            .title { color: #333; }
            #hero { padding: 2rem; }
            @media (max-width: 600px) {
              .title { color: red; }
            }
            .other { color: blue; }
            """;

    private static ElementRange element(String tag, String id, String... classes) {
        return new ElementRange("oid-1", "index.html", tag, 0, 0, id, List.of(classes));
    }

    @Test
    void classSelectorMatchesEveryRuleForThatClass() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("h1", "", "title"), 10);

        assertThat(rules).extracting(CssRule::selector)
                .containsExactly(".title", ".title");
        assertThat(rules).extracting(CssRule::id).containsExactly("css-1", "css-2");
    }

    @Test
    void nestedMediaRuleKeepsItsOwnText() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("h1", "", "title"), 10);

        assertThat(rules.get(1).text(CSS)).isEqualTo(".title { color: red; }");
    }

    @Test
    void idSelectorMatches() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("section", "hero"), 10);

        assertThat(rules).extracting(CssRule::selector).containsExactly("#hero");
    }

    @Test
    void tagSelectorMatches() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("h1", ""), 10);

        assertThat(rules).isEmpty();
    }

    @Test
    void unrelatedRulesAreIgnored() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("div", "", "missing"), 10);

        assertThat(rules).isEmpty();
    }

    @Test
    void limitStopsEarly() {
        List<CssRule> rules = StyleRules.forElement(Map.of("style.css", CSS),
                element("h1", "", "title"), 1);

        assertThat(rules).hasSize(1);
    }
}
