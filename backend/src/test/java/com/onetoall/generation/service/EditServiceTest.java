package com.onetoall.generation.service;

import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.protocol.CodeProtocol;
import com.onetoall.generation.protocol.GenerationPlan;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EditServiceTest {

    private static final String HTML = """
            <!doctype html>
            <html>
            <head><link rel="stylesheet" href="style.css"></head>
            <body>
              <h1 data-oid="title-1" class="title">旧标题</h1>
              <p data-oid="hint-1" class="hint">提示</p>
              <button data-oid="btn-1">确定</button>
            </body>
            </html>
            """;

    private static final String CSS = ".title { color: #333; }\n.hint { color: #999; }\n";

    private AppMapper appMapper;
    private AppFileMapper appFileMapper;
    private TaskService taskService;
    private VersionService versionService;
    private ChatService chatService;
    private ModelGateway modelGateway;
    private RuntimeChecker runtimeChecker;
    private EditService editService;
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
        when(versionService.files(1L)).thenReturn(List.of(file("index.html", HTML), file("style.css", CSS)));
        when(chatService.requirementOf(7L)).thenReturn("标题改成深棕色");

        App app = new App();
        app.setId(1L);
        app.setStatus(App.STATUS_READY);
        when(appMapper.selectById(1L)).thenReturn(app);

        AppProperties properties = new AppProperties(
                new AppProperties.Jwt("secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"));
        ObjectMapper objectMapper = new ObjectMapper();
        TaskSupport taskSupport = new TaskSupport(appMapper, appFileMapper, versionService,
                chatService);
        editService = new EditService(appMapper, taskSupport, taskService, versionService,
                chatService, modelGateway, new CodeProtocol(objectMapper), new StaticChecker(),
                runtimeChecker, new PreviewTokenService(properties), objectMapper);

        task = new GenerationTask();
        task.setId(7L);
        task.setAppId(1L);
        task.setUserId(2L);
        task.setType("edit");
        task.setPayload("{\"oid\":\"title-1\"}");
    }

    @Test
    void savesOnlyThePatchedFragment() {
        when(modelGateway.stream(anyString(), anyString(), any())).thenReturn(
                new ModelGateway.ModelReply("""
                        {"element":"<h1 data-oid=\\"title-1\\" class=\\"title\\">新标题</h1>",
                         "styles":[{"id":"css-1","content":".title { color: #8b5a2b; }"}]}
                        """, 10, 20));
        AppVersion version = new AppVersion();
        version.setId(9L);
        version.setVersionNo(3);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_EDIT)))
                .thenReturn(version);

        CapturingSink sink = new CapturingSink();
        editService.run(task, sink);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> files = ArgumentCaptor.forClass(Map.class);
        verify(versionService).save(eq(1L), eq(2L), eq(7L), files.capture(),
                eq(VersionService.SOURCE_EDIT));
        assertThat(files.getValue().get("index.html"))
                .contains("新标题")
                .contains("<p data-oid=\"hint-1\" class=\"hint\">提示</p>");
        assertThat(files.getValue().get("style.css")).contains("#8b5a2b");
        assertThat(sink.done).containsEntry("versionNo", 3);
        assertThat(sink.error).isNull();
        verify(runtimeChecker).check(any());
        verify(taskService).markSucceeded(eq(7L), eq(10), eq(20));
    }

    @Test
    void appliesTheScriptPatchReturnedByTheModel() {
        String html = """
                <!doctype html>
                <html>
                <head><link rel="stylesheet" href="style.css"></head>
                <body>
                  <h1 data-oid="title-1">旧标题</h1>
                  <p data-oid="hint-1">说明</p>
                  <button data-oid="btn-1">按钮</button>
                  <script src="app.js"></script>
                </body>
                </html>
                """;
        String js = """
                const text = "旧标题";
                document.querySelector('[data-oid="title-1"]').textContent = text;
                """;
        when(versionService.files(1L)).thenReturn(List.of(
                file("index.html", html),
                file("style.css", ".title { color: #333; }"),
                file("app.js", js)));
        when(chatService.requirementOf(7L)).thenReturn("标题改成新标题");
        when(modelGateway.stream(anyString(), anyString(), any())).thenReturn(
                new ModelGateway.ModelReply("""
                        {"element":"<h1 data-oid=\\"title-1\\">新标题</h1>",
                         "scripts":[{"path":"app.js","oldContent":"const text = \\"旧标题\\";","newContent":"const text = \\"新标题\\";"}]}
                        """, 10, 20));
        AppVersion version = new AppVersion();
        version.setId(9L);
        version.setVersionNo(5);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_EDIT)))
                .thenReturn(version);

        CapturingSink sink = new CapturingSink();
        editService.run(task, sink);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> files = ArgumentCaptor.forClass(Map.class);
        verify(versionService).save(eq(1L), eq(2L), eq(7L), files.capture(),
                eq(VersionService.SOURCE_EDIT));
        assertThat(files.getValue().get("index.html")).contains("新标题");
        assertThat(files.getValue().get("app.js")).contains("const text = \"新标题\";");
        assertThat(sink.done).containsEntry("versionNo", 5);
        assertThat(sink.error).isNull();
    }

    @Test
    void acceptsAScriptOnlyPatchWithoutAnElement() {
        String html = """
                <!doctype html>
                <html>
                <head><link rel="stylesheet" href="style.css"></head>
                <body>
                  <h1 data-oid="title-1">旧标题</h1>
                  <p data-oid="hint-1">说明</p>
                  <button data-oid="btn-1">按钮</button>
                  <script src="app.js"></script>
                </body>
                </html>
                """;
        String js = """
                const text = "旧标题";
                document.querySelector('[data-oid="title-1"]').textContent = text;
                """;
        when(versionService.files(1L)).thenReturn(List.of(
                file("index.html", html),
                file("style.css", ".title { color: #333; }"),
                file("app.js", js)));
        when(chatService.requirementOf(7L)).thenReturn("标题改成新标题");
        when(modelGateway.stream(anyString(), anyString(), any())).thenReturn(
                new ModelGateway.ModelReply("""
                        {"scripts":[{"path":"app.js","oldContent":"const text = \\"旧标题\\";","newContent":"const text = \\"新标题\\";"}]}
                        """, 10, 20));
        AppVersion version = new AppVersion();
        version.setId(9L);
        version.setVersionNo(6);
        when(versionService.save(eq(1L), eq(2L), eq(7L), any(), eq(VersionService.SOURCE_EDIT)))
                .thenReturn(version);

        CapturingSink sink = new CapturingSink();
        editService.run(task, sink);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> files = ArgumentCaptor.forClass(Map.class);
        verify(versionService).save(eq(1L), eq(2L), eq(7L), files.capture(),
                eq(VersionService.SOURCE_EDIT));
        assertThat(files.getValue().get("app.js")).contains("const text = \"新标题\";");
        assertThat(files.getValue().get("index.html")).isEqualTo(html);
        assertThat(sink.done).containsEntry("versionNo", 6);
        assertThat(sink.error).isNull();
    }

    @Test
    void invalidPatchIsRetriedOnceThenRejected() {
        when(modelGateway.stream(anyString(), anyString(), any())).thenReturn(
                new ModelGateway.ModelReply(
                        "{\"element\":\"<h1 class=\\\"title\\\">新标题</h1>\"}", 10, 20));

        CapturingSink sink = new CapturingSink();
        editService.run(task, sink);

        verify(modelGateway, times(2)).stream(anyString(), anyString(), any());
        verify(versionService, never()).save(any(), any(), any(), any(), any());
        verify(taskService).markFailed(eq(7L), anyString());
        assertThat(sink.error).containsEntry("code", "PATCH_INVALID");
    }

    @Test
    void missingElementFailsWithoutCallingTheModel() {
        task.setPayload("{\"oid\":\"ghost-1\"}");

        CapturingSink sink = new CapturingSink();
        editService.run(task, sink);

        verify(modelGateway, never()).stream(anyString(), anyString(), any());
        verify(versionService, never()).save(any(), any(), any(), any(), any());
        assertThat(sink.error).containsEntry("code", "ELEMENT_NOT_FOUND");
    }

    private static AppFile file(String path, String content) {
        AppFile file = new AppFile();
        file.setPath(path);
        file.setContent(content);
        return file;
    }

    private static final class CapturingSink implements GenerationSink {

        private Map<String, Object> done;
        private Map<String, Object> error;

        @Override
        public void plan(List<GenerationPlan.FileSpec> files) {
        }

        @Override
        public void delta(String scope, String text) {
        }

        @Override
        public void file(String path, int bytes) {
        }

        @Override
        public void check(boolean passed, List<String> errors) {
        }

        @Override
        public void runtime(RuntimeReport report) {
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
