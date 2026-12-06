package com.onetoall.generation.protocol;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilePathsTest {

    @Test
    void normalizesRelativePath() {
        assertThat(FilePaths.normalize("./assets/style.css")).isEqualTo("assets/style.css");
    }

    @Test
    void normalizesDirectories() {
        assertThat(FilePaths.normalizeDir("")).isEmpty();
        assertThat(FilePaths.normalizeDir(".")).isEmpty();
        assertThat(FilePaths.normalizeDir("src")).isEqualTo("src/");
        assertThat(FilePaths.normalizeDir("./src/")).isEqualTo("src/");
        assertThatThrownBy(() -> FilePaths.normalizeDir("../other"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalizeDir("/etc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTraversalAndAbsolutePaths() {
        assertThatThrownBy(() -> FilePaths.normalize("../secret.js"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalize("/etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnsupportedExtension() {
        assertThatThrownBy(() -> FilePaths.normalize("run.sh"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTraversalHiddenFilesAndWindowsPaths() {
        assertThatThrownBy(() -> FilePaths.normalize("assets/../../secret.js"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalize("assets/./style.css"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalize(".env"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalize("C:\\windows\\init.js"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilePaths.normalize("assets\\..\\..\\x.css"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
