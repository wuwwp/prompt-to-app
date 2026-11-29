package com.onetoall.generation.protocol;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TailwindInjectorTest {

    private final TailwindInjector injector = new TailwindInjector();

    @Test
    void injectsScriptWhenUtilityClassesAreUsed() {
        String html = "<html><head><title>x</title></head><body class=\"bg-gray-100 p-4\"></body></html>";

        String result = injector.inject(html);

        assertThat(result).contains("<script src=\"https://cdn.tailwindcss.com\"></script>")
                .contains("</head>");
    }

    @Test
    void leavesSemanticClassNamesAlone() {
        String html = "<html><head><title>x</title></head><body class=\"todo-list\"></body></html>";

        assertThat(injector.inject(html)).isEqualTo(html);
    }

    @Test
    void doesNotInjectTwice() {
        String html = "<html><head><script src=\"https://cdn.tailwindcss.com\"></script></head>"
                + "<body class=\"flex\"></body></html>";

        assertThat(injector.inject(html)).isEqualTo(html);
    }
}
