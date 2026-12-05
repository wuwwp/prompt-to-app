package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 编辑循环的契约：模型看到的是完整文件与逐字上下文，不是被截断的片段。
 */
class EditAgentTest {

    @Test
    void readFileObservationKeepsTheWholeFile() {
        String marker = "marker-at-the-end-of-the-file";
        String content = "x".repeat(5_000) + "\n" + marker;
        RecordingGateway gateway = new RecordingGateway(
                "{\"action\":\"read_file\",\"path\":\"index.html\"}",
                "{\"action\":\"finish\"}");

        run(gateway, Map.of("index.html", content));

        assertThat(gateway.prompts).hasSize(2);
        assertThat(gateway.prompts.get(1)).contains(marker);
    }

    @Test
    void cancellationStopsBeforeTheNextModelCall() {
        RecordingGateway gateway = new RecordingGateway(
                "{\"action\":\"read_file\",\"path\":\"index.html\"}",
                "{\"action\":\"finish\"}");
        AppProperties properties = TestAppProperties.defaults();
        EditAgent agent = new EditAgent(gateway, new ObjectMapper(), properties);
        boolean[] canceled = {false};
        Map<String, String> input = new LinkedHashMap<>(Map.of("index.html", "<h1>标题</h1>"));

        EditAgent.Result result = agent.run(
                new EditAgent.Request("改一下", "#target", "h1", "旧文字",
                        "/index.html", input, List.of(), () -> canceled[0]),
                changed -> List.of(), step -> canceled[0] = true);

        assertThat(result.stopReason()).isEqualTo("canceled");
        assertThat(gateway.prompts).hasSize(1);
    }

    @Test
    void writeFileContentDoesNotCrowdOutTheTranscript() {
        String content = "const value = 1;\n".repeat(700);
        RecordingGateway gateway = new RecordingGateway(
                "{\"action\":\"write_file\",\"path\":\"app.js\",\"content\":"
                        + quote(content) + "}",
                "{\"action\":\"finish\"}");

        run(gateway, Map.of("app.js", "const value = 0;\n"));

        assertThat(gateway.prompts.get(1))
                .contains("write_file path=app.js content=" + content.length() + " 字符")
                .doesNotContain("const value = 1;");
    }

    private static void run(RecordingGateway gateway, Map<String, String> files) {
        AppProperties properties = TestAppProperties.defaults();
        EditAgent agent = new EditAgent(gateway, new ObjectMapper(), properties);
        Map<String, String> input = new LinkedHashMap<>(files);
        agent.run(new EditAgent.Request("改一下", "#target", "h1", "旧文字",
                        "/index.html", input, List.of(), () -> false),
                changed -> List.of(), step -> {
                });
    }

    private static String quote(String text) {
        return new ObjectMapper().writeValueAsString(text);
    }

    private static final class RecordingGateway implements ModelGateway {

        private final Deque<String> replies;
        private final List<String> prompts = new ArrayList<>();

        private RecordingGateway(String... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        @Override
        public ModelReply complete(String system, String user) {
            prompts.add(user);
            return new ModelReply(replies.removeFirst(), 1, 1);
        }

        @Override
        public ModelReply stream(String system, String user, Consumer<String> onDelta) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String modelName() {
            return "recording";
        }
    }
}
