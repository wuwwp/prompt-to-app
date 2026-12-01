package com.onetoall.generation.preview;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewModeTest {

    @Test
    void noQueryMeansViewMode() {
        assertThat(PreviewMode.of(null)).isEqualTo(PreviewMode.VIEW);
        assertThat(PreviewMode.of("")).isEqualTo(PreviewMode.VIEW);
    }

    @Test
    void editFlagTurnsOnEditMode() {
        assertThat(PreviewMode.of("edit=1")).isEqualTo(PreviewMode.EDIT);
        assertThat(PreviewMode.of("theme=light&edit=1")).isEqualTo(PreviewMode.EDIT);
    }

    @Test
    void otherValuesStayInViewMode() {
        assertThat(PreviewMode.of("edit=0")).isEqualTo(PreviewMode.VIEW);
        assertThat(PreviewMode.of("v=edit=1")).isEqualTo(PreviewMode.VIEW);
    }
}
