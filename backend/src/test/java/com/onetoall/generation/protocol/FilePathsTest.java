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
}
