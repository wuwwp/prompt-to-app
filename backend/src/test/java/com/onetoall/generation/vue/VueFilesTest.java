package com.onetoall.generation.vue;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class VueFilesTest {

    @Test
    void recognizesVueArtifactsAndStripsTheSourcePrefix() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "built");
        files.put("source/src/App.vue", "<template />");
        files.put("source/package.json", "{}");

        assertThat(VueFiles.isVue(files)).isTrue();
        assertThat(VueFiles.sourcePaths(files)).containsExactly("src/App.vue");
        assertThat(VueFiles.editableSources(files)).containsOnlyKeys("src/App.vue");
    }

    @Test
    void combineKeepsDistConfigAndTheLatestSources() {
        VueBuildService.BuildResult built = new VueBuildService.BuildResult(
                Map.of("index.html", "dist", "assets/app.js", "js"),
                Map.of("source/package.json", "{}", "source/src/App.vue", "old"));

        Map<String, String> files = VueFiles.combine(built,
                Map.of("src/App.vue", "new", "src/views/Home.vue", "home"));

        assertThat(files).containsEntry("index.html", "dist");
        assertThat(files).containsEntry("source/package.json", "{}");
        assertThat(files).containsEntry("source/src/App.vue", "new");
        assertThat(files).containsEntry("source/src/views/Home.vue", "home");
        assertThat(VueFiles.isVue(files)).isTrue();
    }

    @Test
    void staticFilesAreNotVue() {
        assertThat(VueFiles.isVue(Map.of("index.html", "x", "style.css", "y"))).isFalse();
    }
}
