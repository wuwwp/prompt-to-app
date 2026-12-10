package com.onetoall.generation.sse;

import com.onetoall.generation.protocol.GenerationPlan;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生成事件的出口：只写入事件日志，由订阅接口按序号推给各自的连接。
 * 执行方与连接解耦，浏览器断开不会中止任务。
 */
public class SseGenerationSink implements GenerationSink {

    private static final int DELTA_FLUSH_CHARS = 160;
    private static final long DELTA_FLUSH_NANOS = 400_000_000L;

    private final Long taskId;
    private final TaskEventStore store;
    private final StringBuilder pending = new StringBuilder();
    private String pendingScope = "";
    private long lastFlushAt = System.nanoTime();

    public SseGenerationSink(Long taskId, TaskEventStore store) {
        this.taskId = taskId;
        this.store = store;
    }

    @Override
    public void plan(List<GenerationPlan.FileSpec> files) {
        flushDelta();
        List<Map<String, Object>> payload = files.stream()
                .map(file -> Map.<String, Object>of("path", file.path(), "role", file.role()))
                .toList();
        emit("plan", Map.of("files", payload));
    }

    @Override
    public void delta(String scope, String text) {
        if (!scope.equals(pendingScope)) {
            flushDelta();
            pendingScope = scope;
        }
        pending.append(text);
        if (pending.length() >= DELTA_FLUSH_CHARS
                || System.nanoTime() - lastFlushAt >= DELTA_FLUSH_NANOS) {
            flushDelta();
        }
    }

    @Override
    public void file(String path, int bytes) {
        flushDelta();
        emit("file", Map.of("path", path, "bytes", bytes));
    }

    @Override
    public void check(boolean passed, List<String> errors) {
        flushDelta();
        emit("check", Map.of("passed", passed, "errors", errors));
    }

    @Override
    public void runtime(com.onetoall.generation.runtime.RuntimeReport report) {
        flushDelta();
        emit("runtime", Map.of(
                "status", report.status().name().toLowerCase(),
                "errors", report.errors(),
                "reason", report.reason()));
    }

    @Override
    public void acceptance(boolean repairing) {
        flushDelta();
        emit("acceptance", Map.of("repairing", repairing));
    }

    @Override
    public void done(Map<String, Object> data) {
        flushDelta();
        emit("done", data);
    }

    @Override
    public void error(String code, String message) {
        flushDelta();
        emit("error", errorData(code, message));
    }

    public static Map<String, Object> errorData(String code, String message) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("code", code);
        data.put("message", message);
        return data;
    }

    private void flushDelta() {
        if (pending.isEmpty()) {
            return;
        }
        emit("delta", Map.of("scope", pendingScope, "text", pending.toString()));
        pending.setLength(0);
        lastFlushAt = System.nanoTime();
    }

    private void emit(String type, Map<String, Object> data) {
        store.append(taskId, type, data);
    }
}
