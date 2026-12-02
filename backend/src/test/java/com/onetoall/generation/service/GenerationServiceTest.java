package com.onetoall.generation.service;

import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.config.AppProperties;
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
    private RuntimeChecker runtimeChecker;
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
        runtimeChecker = mock(RuntimeChecker.class);
        when(runtimeChecker.check(any())).thenReturn(RuntimeReport.ok());

        AppProperties properties = new AppProperties(
                new AppProperties.Jwt("secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"));
        RuntimeCheckProperties runtimeCheck =
                new RuntimeCheckProperties(false, "msedge", 25, 1);
        ObjectMapper objectMapper = new ObjectMapper();
        TaskSupport taskSupport = new TaskSupport(appMapper, appFileMapper, versionService,
                chatService);
        generationService = new GenerationService(appMapper, taskSupport, taskService,
                versionService, chatService, modelGateway, new CodeProtocol(objectMapper),
                new StaticChecker(), new TailwindInjector(),
                new PreviewTokenService(properties), runtimeChecker, properties, runtimeCheck,
                objectMapper);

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

    @Test
    void savesVersionOnlyAfterTheWholePagePassesChecks() {
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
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
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(1));
            return reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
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
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation -> {
            captured.add(invocation.getArgument(1));
            return reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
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
        when(runtimeChecker.check(any())).thenReturn(
                RuntimeReport.failed(List.of("控制台：Uncaught TypeError")),
                RuntimeReport.ok());
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(1);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        verify(runtimeChecker, times(2)).check(any());
        verify(modelGateway, times(7)).stream(anyString(), anyString(), any());
        verify(versionService).save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_GENERATE));
        assertThat(sink.done).isNotNull();
        assertThat(sink.error).isNull();
    }

    @Test
    void failedCheckLeavesNoVersion() {
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation ->
                reply(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                        true));

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        verify(versionService, never()).save(any(), any(), any(), any(), any());
        verify(taskService).markFailed(eq(7L), anyString());
        assertThat(sink.done).isNull();
        assertThat(sink.error).isNotNull();
        assertThat(sink.error).containsEntry("code", "CHECK_FAILED");
        assertThat(sink.checkPassed).isFalse();
    }

    @Test
    void duplicateOidsAreRenamedInsteadOfFailing() {
        when(modelGateway.stream(anyString(), anyString(), any())).thenAnswer(invocation -> {
            String system = invocation.getArgument(0);
            Consumer<String> onDelta = invocation.getArgument(2);
            onDelta.accept("chunk");
            String content = system.contains("JSON")
                    ? "{\"files\":[{\"path\":\"index.html\",\"role\":\"页面\"}]}"
                    : page("""
                    <h1 data-oid="clock-1">时钟</h1>
                    <p data-oid="clock-1">重复了</p>
                    <span data-oid="clock-2">秒</span>
                    """);
            return new ModelGateway.ModelReply(content, 10, 20);
        });
        AppVersion version = new AppVersion();
        version.setId(99L);
        version.setVersionNo(1);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(),
                eq(VersionService.SOURCE_GENERATE))).thenReturn(version);

        CapturingSink sink = new CapturingSink();
        generationService.run(task, sink);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> files = ArgumentCaptor.forClass(Map.class);
        verify(versionService).save(eq(1L), eq(2L), eq(7L), files.capture(),
                eq(VersionService.SOURCE_GENERATE));
        assertThat(files.getValue().get("index.html")).contains("data-oid=\"clock-1-2\"");
        assertThat(sink.error).isNull();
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
                    <h1 data-oid="title-1">待办</h1>
                    <p data-oid="hint-1">今天要做什么？</p>
                    <button data-oid="btn-1">添加</button>
                    <script src="https://evil.example/x.js"></script>
                    <link rel="stylesheet" href="style.css">
                    <script src="app.js"></script>
                    """) : page("""
                    <h1 data-oid="title-1">待办</h1>
                    <p data-oid="hint-1">今天要做什么？</p>
                    <button data-oid="btn-1">添加</button>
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
                <body data-oid="page-1">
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
