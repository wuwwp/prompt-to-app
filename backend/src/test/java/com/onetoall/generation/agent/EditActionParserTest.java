package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EditActionParserTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void parsesTheSupportedActions() {
        assertThat(EditActionParser.parse("{\"action\":\"list_files\"}", mapper).action())
                .isEqualTo(EditAction.LIST_FILES);
        assertThat(EditActionParser.parse(
                "{\"action\":\"read_file\",\"path\":\"index.html\"}", mapper).path())
                .isEqualTo("index.html");
        assertThat(EditActionParser.parse(
                "{\"action\":\"search\",\"query\":\"标题\"}", mapper).query())
                .isEqualTo("标题");
        assertThat(EditActionParser.parse(
                "{\"action\":\"replace_in_file\",\"path\":\"app.js\",\"search\":\"a\","
                        + "\"replace\":\"b\"}", mapper).replace())
                .isEqualTo("b");
        assertThat(EditActionParser.parse(
                "{\"action\":\"write_file\",\"path\":\"a.css\",\"content\":\"\"}", mapper).content())
                .isEmpty();
        assertThat(EditActionParser.parse("{\"action\":\"check\"}", mapper).action())
                .isEqualTo(EditAction.CHECK);
        assertThat(EditActionParser.parse("{\"action\":\"finish\"}", mapper).action())
                .isEqualTo(EditAction.FINISH);
    }

    @Test
    void acceptsAnEmptyReplacement() {
        assertThat(EditActionParser.parse(
                "{\"action\":\"replace_in_file\",\"path\":\"app.js\",\"search\":\"a\","
                        + "\"replace\":\"\"}", mapper).replace())
                .isEmpty();
    }

    @Test
    void rejectsUnknownActions() {
        assertThatThrownBy(() -> EditActionParser.parse("{\"action\":\"delete_file\"}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("未知动作");
    }

    @Test
    void rejectsMissingRequiredFields() {
        assertThatThrownBy(() -> EditActionParser.parse("{\"action\":\"read_file\"}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("path");
        assertThatThrownBy(() -> EditActionParser.parse(
                "{\"action\":\"replace_in_file\",\"path\":\"app.js\",\"search\":\"a\"}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("replace");
    }

    @Test
    void parsesThePlanContract() {
        EditAction action = EditActionParser.parse(
                "{\"action\":\"plan\",\"routes\":[{\"path\":\"/\",\"name\":\"home\"}],"
                        + "\"pages\":[{\"name\":\"home\",\"role\":\"列表\"}]}", mapper);

        assertThat(action.action()).isEqualTo(EditAction.PLAN);
        assertThat(action.content())
                .contains("\"name\":\"home\"")
                .contains("列表");
    }

    @Test
    void rejectsAPlanWithoutRoutesOrNames() {
        assertThatThrownBy(() -> EditActionParser.parse(
                "{\"action\":\"plan\",\"pages\":[{\"name\":\"home\"}]}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("routes");
        assertThatThrownBy(() -> EditActionParser.parse(
                "{\"action\":\"plan\",\"routes\":[{\"path\":\"/\"}],\"pages\":[{\"name\":\"home\"}]}",
                mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("name");
    }

    @Test
    void parsesABatchWrite() {
        EditAction action = EditActionParser.parse(
                "{\"action\":\"write_files\",\"files\":["
                        + "{\"path\":\"src/a.vue\",\"content\":\"<template/>\"},"
                        + "{\"path\":\"src/b.vue\",\"content\":\"<template />\"}]}", mapper);

        assertThat(action.action()).isEqualTo(EditAction.WRITE_FILES);
        assertThat(action.writes()).extracting(EditAction.FileWrite::path)
                .containsExactly("src/a.vue", "src/b.vue");
        assertThat(action.writes().get(0).content()).isEqualTo("<template/>");
    }

    @Test
    void rejectsABatchWriteWithoutFilesOrWithMissingContent() {
        assertThatThrownBy(() -> EditActionParser.parse(
                "{\"action\":\"write_files\",\"files\":[]}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("files");
        assertThatThrownBy(() -> EditActionParser.parse(
                "{\"action\":\"write_files\",\"files\":[{\"path\":\"src/a.vue\"}]}", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("src/a.vue");
    }

    @Test
    void rejectsNonJsonText() {
        assertThatThrownBy(() -> EditActionParser.parse("好的，我来修改", mapper))
                .isInstanceOf(GenerationException.class)
                .hasMessageContaining("JSON");
    }
}
