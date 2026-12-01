package com.onetoall.generation.service;

import com.onetoall.generation.entity.AppFile;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class VersionServiceTest {

    @Test
    void identicalFileIsNotRewritten() {
        AppFile existing = row(11L, "index.html", "<h1>hi</h1>");

        VersionService.FileDiff diff = VersionService.diff(
                Map.of("index.html", "<h1>hi</h1>"), List.of(existing));

        assertThat(diff.inserts()).isEmpty();
        assertThat(diff.updates()).isEmpty();
        assertThat(diff.deleteIds()).isEmpty();
        assertThat(diff.sizeBytes()).isEqualTo(11);
    }

    @Test
    void changedFileUpdatesTheSameRow() {
        AppFile existing = row(11L, "index.html", "<h1>old</h1>");

        VersionService.FileDiff diff = VersionService.diff(
                Map.of("index.html", "<h1>new</h1>"), List.of(existing));

        assertThat(diff.inserts()).isEmpty();
        assertThat(diff.updates()).hasSize(1);
        AppFile updated = diff.updates().get(0);
        assertThat(updated.getId()).isEqualTo(11L);
        assertThat(updated.getContent()).isEqualTo("<h1>new</h1>");
        assertThat(updated.getHash())
                .isEqualTo(VersionService.sha256("<h1>new</h1>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void newFileIsInserted() {
        VersionService.FileDiff diff = VersionService.diff(
                Map.of("style.css", "body{}"), List.of());

        assertThat(diff.inserts()).hasSize(1);
        assertThat(diff.inserts().get(0).getPath()).isEqualTo("style.css");
        assertThat(diff.updates()).isEmpty();
        assertThat(diff.deleteIds()).isEmpty();
    }

    @Test
    void missingFileIsDeleted() {
        AppFile kept = row(11L, "index.html", "<h1>hi</h1>");
        AppFile dropped = row(12L, "app.js", "console.log(1)");

        VersionService.FileDiff diff = VersionService.diff(
                Map.of("index.html", "<h1>hi</h1>"), List.of(kept, dropped));

        assertThat(diff.inserts()).isEmpty();
        assertThat(diff.updates()).isEmpty();
        assertThat(diff.deleteIds()).containsExactly(12L);
    }

    @Test
    void sizeCountsUtf8BytesOfEveryFile() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "<p>中文</p>");
        files.put("style.css", "body{}");

        int expected = "<p>中文</p>".getBytes(StandardCharsets.UTF_8).length
                + "body{}".getBytes(StandardCharsets.UTF_8).length;
        VersionService.FileDiff diff = VersionService.diff(files, List.of());

        assertThat(diff.sizeBytes()).isEqualTo(expected);
        assertThat(diff.inserts()).hasSize(2);
    }

    private static AppFile row(Long id, String path, String content) {
        AppFile file = new AppFile();
        file.setId(id);
        file.setPath(path);
        file.setContent(content);
        file.setHash(VersionService.sha256(content.getBytes(StandardCharsets.UTF_8)));
        return file;
    }
}
