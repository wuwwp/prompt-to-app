package com.onetoall.deploy.service;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class VersionArchiveTest {

    @Test
    void keepsGeneratedFilesAndDropsEditorScriptsAndBuildOutputs() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.html", "<!doctype html><html></html>");
        files.put("style.css", "body { margin: 0; }");
        files.put("www/app.js", "console.log(1)");
        files.put("editor.js", "injected");
        files.put(".env", "SECRET=1");
        files.put("node_modules/pkg/index.js", "dep");
        files.put("www/node_modules/pkg/index.js", "dep");
        files.put("dist/bundle.js", "built");
        files.put("build/out.js", "built");

        Map<String, String> entries = unzip(VersionArchive.zip(files));

        assertThat(entries).containsOnlyKeys("index.html", "style.css", "www/app.js");
        assertThat(entries.get("index.html")).isEqualTo("<!doctype html><html></html>");
    }

    @Test
    void vueZipKeepsSourceAndSkipsBuiltAssets() throws IOException {
        Map<String, String> files = new java.util.LinkedHashMap<>();
        files.put("index.html", "<html></html>");
        files.put("assets/index-abc.js", "built");
        files.put("source/src/App.vue", "<template><div /></template>");
        files.put("source/package.json", "{}");

        Map<String, String> entries = unzip(VersionArchive.zip(files));

        assertThat(entries).containsOnlyKeys("source/src/App.vue", "source/package.json");
    }

    @Test
    void rejectsPathsOutsideTheArtifactModel() {
        assertThat(VersionArchive.excluded("../secret.txt")).isTrue();
        assertThat(VersionArchive.excluded("/etc/passwd")).isTrue();
        assertThat(VersionArchive.excluded("a\\b.txt")).isTrue();
        assertThat(VersionArchive.excluded("assets/logo.svg")).isFalse();
        assertThat(VersionArchive.excluded("index.html")).isFalse();
        assertThat(VersionArchive.excluded("pages/about.html")).isFalse();
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
