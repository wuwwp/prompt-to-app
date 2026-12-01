package com.onetoall.generation.diff;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LineDiffTest {

    @Test
    void identicalTextIsAllUnchanged() {
        List<LineDiff.Line> lines = LineDiff.compare("a\nb\n", "a\nb\n");

        assertThat(lines).extracting(LineDiff.Line::type).containsOnly("same");
    }

    @Test
    void changedLineShowsOneRemovalAndOneAddition() {
        List<LineDiff.Line> lines = LineDiff.compare("a\nb\nc", "a\nB\nc");

        assertThat(lines).extracting(LineDiff.Line::type)
                .containsExactly("same", "removed", "added", "same");
        assertThat(lines.get(1).text()).isEqualTo("b");
        assertThat(lines.get(2).text()).isEqualTo("B");
    }

    @Test
    void addedLinesAreReported() {
        List<LineDiff.Line> lines = LineDiff.compare("a", "a\nb");

        assertThat(lines).extracting(LineDiff.Line::type).containsExactly("same", "added");
    }

    @Test
    void emptyBaseMeansEverythingIsAdded() {
        List<LineDiff.Line> lines = LineDiff.compare(null, "a\nb");

        assertThat(lines).extracting(LineDiff.Line::type).containsExactly("added", "added");
    }
}
