package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ModelGateway.ToolCall;
import com.onetoall.generation.ai.ModelGateway.ToolExchange;
import com.onetoall.generation.ai.ModelGateway.ToolReply;
import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 编辑循环的契约：模型用原生工具调用发动作，平台把执行结果原样作为工具结果回传。
 */
class EditAgentTest {

    private final AtomicInteger ids = new AtomicInteger();

    @Test
    void readFileObservationIsSentBackAsAToolResult() {
        String marker = "marker-at-the-end-of-the-file";
        String content = "x".repeat(5_000) + "\n" + marker;
        RecordingGateway gateway = new RecordingGateway(
                reply(call("read_file", "{\"path\":\"index.html\"}")),
                reply(call("finish", "{}")));

        run(gateway, Map.of("index.html", content));

        assertThat(gateway.histories).hasSize(2);
        ToolExchange firstTurn = gateway.histories.get(1).getLast();
        assertThat(firstTurn.results()).singleElement()
                .asString()
                .contains(marker);
    }

    @Test
    void cancellationStopsBeforeTheNextModelCall() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("read_file", "{\"path\":\"index.html\"}")),
                reply(call("finish", "{}")));
        EditAgent agent = agent(gateway, TestAppProperties.defaults());
        boolean[] canceled = {false};

        EditAgent.Result result = agent.run(
                new EditAgent.Request("改一下", "#target", "h1", "旧文字",
                        "/index.html", new LinkedHashMap<>(Map.of("index.html", "<h1>标题</h1>")),
                        List.of(), () -> canceled[0]),
                changed -> List.of(), step -> canceled[0] = true);

        assertThat(result.stopReason()).isEqualTo("canceled");
        assertThat(gateway.histories).hasSize(1);
    }

    @Test
    void batchWriteExecutesEveryFileInOneTurn() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("write_files", """
                        {"files":[
                        {"path":"src/a.vue","content":"<template />"},
                        {"path":"src/b.vue","content":"<template />"}]}""")),
                reply(call("finish", "{}")));

        EditAgent.Result result = run(gateway, Map.of("src/App.vue", "<template />"));

        assertThat(result.changedFiles()).containsExactly("src/a.vue", "src/b.vue");
        assertThat(gateway.histories.get(1).getLast().results().getFirst().output())
                .contains("2 / 2");
    }

    @Test
    void aTextOnlyReplyIsNudgedInsteadOfTreatedAsAnAction() {
        RecordingGateway gateway = new RecordingGateway(
                new ToolReply("好的，我来修改。", List.of(), 1, 1, "recording", false),
                reply(call("finish", "{}")));

        run(gateway, Map.of("index.html", "<h1>标题</h1>"));

        assertThat(gateway.histories).hasSize(2);
        assertThat(gateway.histories.get(1).getLast().userMessage()).contains("请继续");
    }

    @Test
    void invalidArgumentsAreReportedBackToTheModel() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("read_file", "{not json")),
                reply(call("finish", "{}")));

        EditAgent.Result result = run(gateway, Map.of("index.html", "<h1>标题</h1>"));

        assertThat(gateway.histories.get(1).getLast().results().getFirst().output())
                .contains("动作不合法");
        assertThat(result.stopReason()).isEqualTo("finish");
    }

    /**
     * check 的意义：模型在循环中间就能拿到编译器看到的那份诊断，
     * 而不是写完 20 个文件、finish、才被打回一次。
     */
    @Test
    void checkToolFeedsTypeErrorsBackIntoTheLoop() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("plan", """
                        {"routes":[{"path":"/","name":"home","title":"首页"}],
                        "pages":[{"name":"首页","sections":["列表"]}]}""")),
                reply(call("write_files", """
                        {"files":[{"path":"src/views/Home.vue","content":"<template />"}]}""")),
                reply(call("check", "{}")),
                reply(call("check", "{}")),
                reply(call("finish", "{}")));
        List<List<String>> diagnostics = List.of(
                List.of("src/views/Home.vue:3:1 [TS2614] Module has no exported member 'EditOutlined'"),
                List.of());
        AtomicInteger calls = new AtomicInteger();
        EditAgent.AgentTools tools = new EditAgent.AgentTools(
                files -> diagnostics.get(Math.min(calls.getAndIncrement(), 1)), null);

        EditAgent.Result result = agent(gateway, TestAppProperties.defaults()).generateVue(
                "旅行计划", new LinkedHashMap<>(Map.of("src/App.vue", "<template />")),
                () -> false, files -> List.of(), step -> {
                }, tools);

        assertThat(result.stopReason()).isEqualTo("finish");
        // histories 记的是每次模型调用前的历史快照：第 4 次调用时才能看到第 1 次 check 的结果
        assertThat(firstCheckOutput(gateway, 3)).contains("TS2614");
        assertThat(firstCheckOutput(gateway, 4)).contains("类型检查通过");
    }

    @Test
    void planIsRejectedWhenTheLoopHasNoPlanTool() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("plan", "{\"routes\":[{\"path\":\"/\",\"name\":\"home\"}],"
                        + "\"pages\":[{\"name\":\"首页\"}]}")),
                reply(call("finish", "{}")));

        run(gateway, Map.of("index.html", "<h1>旧文字</h1>"));

        assertThat(firstToolOutput(gateway, 1, "plan")).contains("当前流程不提供 plan");
        assertThat(gateway.histories.get(1).stream().map(ToolExchange::userMessage))
                .noneMatch(message -> message != null && message.contains("工程契约"));
    }

    @Test
    void checkSaysItIsUnavailableWhenTheTaskCannotTypecheck() {
        RecordingGateway gateway = new RecordingGateway(
                reply(call("check", "{}")),
                reply(call("finish", "{}")));

        run(gateway, Map.of("index.html", "<h1>标题</h1>"));

        assertThat(firstCheckOutput(gateway, 1)).contains("不能跑类型检查");
    }

    /** 第 turn 轮的工具结果里，check 那一条的输出。 */
    private static String firstCheckOutput(RecordingGateway gateway, int turn) {
        return firstToolOutput(gateway, turn, "check");
    }

    private static String firstToolOutput(RecordingGateway gateway, int turn, String name) {
        return gateway.histories.get(turn).getLast().results().stream()
                .filter(result -> name.equals(result.name()))
                .map(ModelGateway.ToolResult::output)
                .findFirst()
                .orElseThrow();
    }

    private EditAgent.Result run(RecordingGateway gateway, Map<String, String> files) {
        return agent(gateway, TestAppProperties.defaults()).run(
                new EditAgent.Request("改一下", "#target", "h1", "旧文字", "/index.html",
                        new LinkedHashMap<>(files), List.of(), () -> false),
                changed -> List.of(), step -> {
                });
    }

    private static EditAgent agent(RecordingGateway gateway, AppProperties properties) {
        return new EditAgent(gateway, new ObjectMapper(), properties);
    }

    private ToolCall call(String name, String arguments) {
        return new ToolCall("call-" + ids.incrementAndGet(), name, arguments);
    }

    private static ToolReply reply(ToolCall... calls) {
        return new ToolReply("", List.of(calls), 1, 1, "recording", false);
    }

    private static final class RecordingGateway implements ModelGateway {

        private final Deque<ToolReply> replies;
        private final List<List<ToolExchange>> histories = new ArrayList<>();
        private final List<String> prompts = new ArrayList<>();

        private RecordingGateway(ToolReply... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        @Override
        public ToolReply completeWithTools(String system, String user,
                                           List<ToolExchange> history,
                                           List<ToolDescriptor> tools) {
            prompts.add(user);
            histories.add(new ArrayList<>(history));
            return replies.isEmpty() ? reply(new ToolCall("auto-finish", "finish", "{}"))
                    : replies.removeFirst();
        }

        @Override
        public ModelReply complete(String system, String user) {
            throw new UnsupportedOperationException();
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
