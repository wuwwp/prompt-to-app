package com.onetoall.generation.service;

import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.config.AppProperties;
import com.onetoall.support.TestAppProperties;
import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.protocol.CodeProtocol;
import com.onetoall.generation.protocol.GenerationPlan;
import com.onetoall.generation.protocol.TailwindInjector;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GenerationServiceTest {

    private AppMapper appMapper;
    private AppFileMapper appFileMapper;
    private TaskService taskService;
    private VersionService versionService;
    private ChatService chatService;
    private ModelGateway modelGateway;
    private com.onetoall.generation.ai.CodeGenTypeRouter codeGenTypeRouter;
    private RuntimeChecker runtimeChecker;
    private com.onetoall.generation.agent.EditAgent editAgent;
    private GenerationService generationService;
    private GenerationTask task;

    @BeforeEach
    void setUp() {
        appMapper = mock(AppMapper.class);
        appFileMapper = mock(AppFileMapper.class);
        taskService = mock(TaskService.class);
        versionService = mock(VersionService.class);
        chatService = mock(ChatService.class);
        modelGateway = mock(ModelGateway.class);
        codeGenTypeRouter = mock(com.onetoall.generation.ai.CodeGenTypeRouter.class);
        when(codeGenTypeRouter.route(anyString())).thenReturn(
                new com.onetoall.generation.ai.CodeGenTypeRouter.Route(
                        com.onetoall.app.entity.App.GEN_TYPE_STATIC, 0, 0, "qwen3.7-flash"));
        runtimeChecker = mock(RuntimeChecker.class);
        editAgent = mock(com.onetoall.generation.agent.EditAgent.class);
        when(runtimeChecker.check(any(), any())).thenReturn(RuntimeReport.ok());

        AppProperties properties = TestAppProperties.defaults();
        RuntimeCheckProperties runtimeCheck =
                new RuntimeCheckProperties(false, "msedge", 25, 1);
        ObjectMapper objectMapper = new ObjectMapper();
        TaskSupport taskSupport = new TaskSupport(appMapper, appFileMapper, versionService,
                chatService);
        generationService = new GenerationService(appMapper, taskSupport, taskService,
                versionService, chatService, modelGateway, codeGenTypeRouter,
                new CodeProtocol(objectMapper),
                new StaticChecker(), new TailwindInjector(),
                new PreviewTokenService(properties), runtimeChecker,
                mock(com.onetoall.generation.vue.VueBuildService.class),
                mock(com.onetoall.generation.vue.VueArtifactPipeline.class),
                editAgent,
                mock(TaskRuntime.class), properties, runtimeCheck, objectMapper, acceptanceStub());

        App app = new App();
        app.setId(1L);
        app.setUserId(2L);
        app.setInitPrompt("做一个待办清单");
        app.setStatus("draft");
        when(appMapper.selectById(1L)).thenReturn(app);
        when(appMapper.updateById(any(App.class))).thenReturn(1);
        when(chatService.requirementOf(7L)).thenReturn("做一个待办清单");

        task = new GenerationTask();
        task.setId(7L);
        task.setAppId(1L);
        task.setUserId(2L);
        task.setStatus(GenerationTask.STATUS_RUNNING);
    }

    static AcceptanceService acceptanceStub() {
        var acceptance = mock(AcceptanceService.class);
        when(acceptance.verify(any(), anyString(), any(), anyInt(), any())).thenAnswer(invocation ->
                new AcceptanceService.Result(invocation.getArgument(2),
                        com.onetoall.generation.runtime.AcceptanceReport.unavailable("测试"), 0, 0, 0, 0, ""));
        return acceptance;
    }

    @Test
    void savesVersionOnlyAfterTheWholePagePassesChecks() {
        when(modelGateway.stream(anyString(), anyString(), any(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(3)));
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(1);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> files = ArgumentCaptor.forClass(Map.class);
        verify(versionService).save(eq(1L), eq(2L), eq(7L), files.capture(),
                eq(VersionService.SOURCE_GENERATE));
        assertThat(files.getValue()).containsKeys("index.html", "style.css", "app.js");
        assertThat(sink.planFiles).hasSize(3);
        assertThat(sink.files).containsExactly("index.html", "style.css", "app.js");
        assertThat(sink.checkPassed).isTrue();
        assertThat(sink.done).containsEntry("versionNo", 1);
        assertThat(sink.error).isNull();
        verify(taskService).markSucceeded(eq(7L), eq(40), eq(80));
    }

    @Test
    void modificationCarriesOriginalPromptAndPreviousFiles() {
        App ready = new App();
        ready.setId(1L);
        ready.setUserId(2L);
        ready.setInitPrompt("做一个待办清单");
        ready.setStatus(App.STATUS_READY);
        when(appMapper.selectById(1L)).thenReturn(ready);
        when(chatService.requirementOf(7L)).thenReturn("把标题改成红色");
        AppFile oldIndex = new AppFile();
        oldIndex.setPath("index.html");
        oldIndex.setContent("<html><h1>OLD-MARKER</h1></html>");
        when(versionService.files(1L)).thenReturn(List.of(oldIndex));
        List<String> captured = new ArrayList<>();
        when(modelGateway.stream(anyString(), anyString(), any(), any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(1));
            return reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(3));
        });
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(2);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        generationService.run(task, new CapturingSink());

        assertThat(captured).anySatisfy(prompt -> assertThat(prompt)
                .contains("原始需求：")
                .contains("本次修改要求：")
                .contains("OLD-MARKER"));
    }

    @Test
    void retryStartsFromTheBaseVersionAndAbandonsThePreviousOne() {
        task.setPayload("{\"baseVersionNo\":1,\"abandonFromVersionNo\":2}");
        AppVersion base = new AppVersion();
        base.setId(5L);
        base.setVersionNo(1);
        when(versionService.find(1L, 1)).thenReturn(base);
        when(versionService.snapshot(base))
                .thenReturn(Map.of("index.html", "<html>BASE-MARKER</html>"));
        List<String> captured = new ArrayList<>();
        when(modelGateway.stream(anyString(), anyString(), any(), any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(1));
            return reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(3));
        });
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(3);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(),
                eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        generationService.run(task, new CapturingSink());

        assertThat(captured).anySatisfy(prompt -> assertThat(prompt).contains("BASE-MARKER"));
        verify(versionService).abandonBetween(1L, 2, 3);
    }

    @Test
    void runtimeFailureTriggersOneRepairAndThenSaves() {
        when(runtimeChecker.check(any(), any())).thenReturn(
                RuntimeReport.failed(List.of("控制台：Uncaught TypeError")),
                RuntimeReport.ok());
        when(modelGateway.stream(anyString(), anyString(), any(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(3)));
        when(editAgent.runRepair(anyString(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> new com.onetoall.generation.agent.EditAgent.Result(
                        invocation.getArgument(1), List.of("index.html"), 1, 10, 20,
                        "finish", List.of(), "qwen3.8-flash"));
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(1);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        verify(runtimeChecker, times(2)).check(any(), any());
        verify(editAgent).runRepair(anyString(), any(), any(), any(), any(), any());
        verify(modelGateway, times(4)).stream(anyString(), anyString(), any(), any());
        verify(versionService).save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE));
        assertThat(sink.done).isNotNull();
        assertThat(sink.error).isNull();
    }

    @Test
    void failedCheckLeavesNoVersion() {
        when(modelGateway.stream(anyString(), anyString(), any(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(3),
                        true));

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        verify(versionService, never()).save(any(), any(), any(), any(), any());
        verify(taskService).markFailed(eq(7L), anyString(), anyInt(), anyInt());
        assertThat(sink.done).isNull();
        assertThat(sink.error).isNotNull();
        assertThat(sink.error).containsEntry("code", "CHECK_FAILED");
        assertThat(sink.checkPassed).isFalse();
    }

    private ModelGateway.ModelReply reply(String system, String user, Consumer<String> onDelta) {
        return reply(system, user, onDelta, false);
    }

    private ModelGateway.ModelReply reply(String system, String user, Consumer<String> onDelta,
                                          boolean brokenHtml) {
        onDelta.accept("chunk");
        String content;
        int promptTokens = 10;
        int completionTokens = 20;
        if (system.contains("JSON")) {
            content = """
                    {"files":[
                      {"path":"index.html","role":"页面"},
                      {"path":"style.css","role":"样式"},
                      {"path":"app.js","role":"交互"}
                    ]}
                    """;
        } else if (user.contains("本次只生成：index.html")) {
            content = brokenHtml ? page("""
                    <h1>待办</h1>
                    <p>今天要做什么？</p>
                    <button>添加</button>
                    <script src="https://evil.example/x.js"></script>
                    <link rel="stylesheet" href="style.css">
                    <script src="app.js"></script>
                    """) : page("""
                    <h1>待办</h1>
                    <p>今天要做什么？</p>
                    <button>添加</button>
                    <link rel="stylesheet" href="style.css">
                    <script src="app.js"></script>
                    """);
        } else if (user.contains("本次只生成：style.css")) {
            content = "body { margin: 0; }\n.card { padding: 16px; }";
        } else {
            content = "function add() { return 1; }\nadd();";
        }
        return new ModelGateway.ModelReply(content, promptTokens, completionTokens);
    }

    private String page(String body) {
        return """
                <!doctype html>
                <html lang="zh-CN">
                <head><meta charset="utf-8"><title>待办</title></head>
                <body>
                %s
                </body>
                </html>
                """.formatted(body);
    }

    private static final class CapturingSink implements GenerationSink {

        private List<GenerationPlan.FileSpec> planFiles = List.of();
        private final List<String> files = new ArrayList<>();
        private boolean checkPassed;
        private RuntimeReport runtime;
        private Map<String, Object> done;
        private Map<String, Object> error;

        @Override
        public void plan(List<GenerationPlan.FileSpec> files) {
            this.planFiles = files;
        }

        @Override
        public void delta(String scope, String text) {
        }

        @Override
        public void file(String path, int bytes) {
            files.add(path);
        }

        @Override
        public void check(boolean passed, List<String> errors) {
            this.checkPassed = passed;
        }

        @Override
        public void runtime(RuntimeReport report) {
            this.runtime = report;
        }

        @Override
        public void done(Map<String, Object> data) {
            this.done = data;
        }

        @Override
        public void error(String code, String message) {
            this.error = Map.of("code", code, "message", message);
        }
    }
}
