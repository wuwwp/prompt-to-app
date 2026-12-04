package com.onetoall.generation.preview;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewEditorTest {

    private final PreviewEditor editor = new PreviewEditor();

    private static final String PAGE = "<!doctype html><html><body><h1>hi</h1></body></html>";

    @Test
    void viewModeKeepsTheFileUntouched() {
        assertThat(editor.decorate("index.html", PAGE, PreviewMode.VIEW)).isEqualTo(PAGE);
    }

    @Test
    void editModeInjectsTheScriptBeforeClosingBody() {
        String decorated = editor.decorate("index.html", PAGE, PreviewMode.EDIT);

        assertThat(decorated).contains("<h1>hi</h1><script src=\"/editor.js\"></script></body>");
    }

    @Test
    void editModeLeavesNonHtmlFilesAlone() {
        String css = "body { margin: 0; }";

        assertThat(editor.decorate("style.css", css, PreviewMode.EDIT)).isEqualTo(css);
    }

    @Test
    void injectingTwiceAddsOnlyOneScript() {
        String once = editor.decorate("index.html", PAGE, PreviewMode.EDIT);

        assertThat(editor.decorate("index.html", once, PreviewMode.EDIT)).isEqualTo(once);
    }

    @Test
    void pageWithoutBodyGetsTheScriptAppended() {
        String fragment = "<h1>hi</h1>";

        assertThat(editor.decorate("index.html", fragment, PreviewMode.EDIT))
                .isEqualTo(fragment + "<script src=\"/editor.js\"></script>");
    }

    @Test
    void scriptReportsSelectedElements() {
        assertThat(editor.script())
                .contains("onetoall-edit-mode")
                .contains("element-selected")
                .contains("selectorFor")
                .contains("pagePath");
    }
}
