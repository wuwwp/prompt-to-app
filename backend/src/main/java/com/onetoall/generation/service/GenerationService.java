package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.ai.GenerationPrompts;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.protocol.CodeProtocol;
import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.protocol.GenerationPlan;
import com.onetoall.generation.protocol.OidDeduplicator;
import com.onetoall.generation.protocol.TailwindInjector;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 阶段 1 的生成链路：规划 → 逐文件生成 → 静态检查 → 保存版本。
 * 在订阅 SSE 的请求线程内执行，阶段 4 再替换为后台任务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationService {

    private final AppMapper appMapper;
    private final AppFileMapper appFileMapper;
    private final TaskService taskService;
    private final VersionService versionService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;
    private final CodeProtocol codeProtocol;
    private final StaticChecker staticChecker;
    private final TailwindInjector tailwindInjector;
    private final PreviewTokenService previewTokenService;
    private final RuntimeChecker runtimeChecker;
    private final AppProperties appProperties;
    private final RuntimeCheckProperties runtimeCheckProperties;
    private final ObjectMapper objectMapper;

    public void run(GenerationTask task, GenerationSink sink) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        int[] usage = new int[2];
        boolean succeeded = false;
        Map<String, Object> doneData = null;
        try {
            App app = appMapper.selectById(appId);
            if (app == null) {
                throw new GenerationException("APP_NOT_FOUND", "应用已删除");
            }
            appMapper.update(null, Wrappers.<App>update()
                    .eq("id", appId)
                    .set("status", App.STATUS_GENERATING));
            taskService.updateProgress(taskId, 5);

            String requirement = requirementOf(task, app);
            Map<String, String> previous = previousFilesFor(task, app);

            GenerationPlan plan = includeExisting(
                    plan(requirement, previous.keySet(), sink, usage), previous);
            sink.plan(plan.files());
            taskService.updateProgress(taskId, 10);

            Map<String, String> files = generateFiles(taskId, plan, requirement, previous,
                    10, 70, sink, usage);

            ensureStaticCheck(files, sink);

            RuntimeReport runtime = runtimeChecker.check(files);
            sink.runtime(runtime);
            int repairRounds = Math.max(0, runtimeCheckProperties.maxRepairRounds());
            for (int round = 0; round < repairRounds && runtime.failed(); round++) {
                String repairRequirement = GenerationPrompts.runtimeRepairUser(
                        requirement, runtime.errors());
                files = generateFiles(taskId, plan, repairRequirement, files, 75, 10, sink, usage);
                ensureStaticCheck(files, sink);
                runtime = runtimeChecker.check(files);
                sink.runtime(runtime);
            }
            if (runtime.failed()) {
                throw new GenerationException("RUNTIME_CHECK_FAILED",
                        "页面运行检查未通过：" + String.join("；", runtime.errors())
                                + "（已自动修复 " + repairRounds + " 轮仍未通过，可以补充说明后再发一次）");
            }
            taskService.updateProgress(taskId, 90);

            AppVersion version = versionService.save(appId, task.getUserId(), taskId, files,
                    VersionService.SOURCE_GENERATE);
            succeeded = true;
            addAssistantMessage(appId, task.getUserId(), summary(files, version), taskId);
            chatService.attachVersion(taskId, version.getVersionNo());
            abandonRetried(task, appId, version.getVersionNo());

            doneData = new LinkedHashMap<>();
            doneData.put("taskId", taskId);
            doneData.put("versionId", version.getId());
            doneData.put("versionNo", version.getVersionNo());
            doneData.put("previewUrl", previewTokenService.latestUrl(appId));
            doneData.put("fileCount", files.size());
            doneData.put("promptTokens", usage[0]);
            doneData.put("completionTokens", usage[1]);
            // 先发 done 再改任务状态，订阅方看到任务结束时 done 一定已经在事件日志里
            sink.done(doneData);
            taskService.markSucceeded(taskId, usage[0], usage[1]);
        } catch (ClientGoneException ex) {
            if (succeeded) {
                // 版本已经保存，只是通知没发出去；补写一条 done，任务按成功处理
                if (doneData != null) {
                    try {
                        sink.done(doneData);
                    } catch (ClientGoneException ignored) {
                        // 连接已断开，事件已尽量写入日志
                    }
                }
                taskService.markSucceeded(taskId, usage[0], usage[1]);
                log.info("client gone after version saved, taskId={}", taskId);
            } else {
                log.info("generation aborted, client gone, taskId={}", taskId);
                taskService.markFailed(taskId, "浏览器连接中断，生成已中止");
                restoreAppStatus(appId);
            }
        } catch (GenerationException ex) {
            fail(task, sink, ex.getCode(), ex.getMessage(), ex);
        } catch (Exception ex) {
            if (succeeded) {
                log.error("post-save step failed, taskId={}", taskId, ex);
                taskService.markSucceeded(taskId, usage[0], usage[1]);
                return;
            }
            fail(task, sink, "INTERNAL_ERROR", "生成失败，请稍后重试", ex);
        }
    }

    private void ensureStaticCheck(Map<String, String> files, GenerationSink sink) {
        List<String> errors = staticChecker.checkProduct(files);
        if (!errors.isEmpty()) {
            sink.check(false, errors);
            throw new GenerationException("CHECK_FAILED", String.join("；", errors));
        }
        sink.check(true, List.of());
    }

    private Map<String, String> generateFiles(Long taskId, GenerationPlan plan, String requirement,
                                              Map<String, String> previous, int progressBase,
                                              int progressSpan, GenerationSink sink, int[] usage) {
        Map<String, String> files = new LinkedHashMap<>();
        Set<String> planned = plan.files().stream().map(GenerationPlan.FileSpec::path)
                .collect(Collectors.toSet());
        int total = plan.files().size();
        for (int index = 0; index < total; index++) {
            GenerationPlan.FileSpec spec = plan.files().get(index);
            String basePrompt = GenerationPrompts.fileUser(requirement, plan, spec, files, previous);
            String content = generateFile(spec.path(), basePrompt, planned, sink, usage);
            if (FilePaths.isHtml(spec.path())) {
                content = tailwindInjector.inject(content);
            }
            files.put(spec.path(), content);
            sink.file(spec.path(), content.getBytes(StandardCharsets.UTF_8).length);
            taskService.updateProgress(taskId, progressBase + (index + 1) * progressSpan / total);
        }
        return files;
    }

    private void fail(GenerationTask task, GenerationSink sink, String code, String message, Exception cause) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        if (cause instanceof GenerationException) {
            log.warn("generation failed, taskId={}, code={}, message={}", taskId, code, message);
        } else {
            log.error("generation crashed, taskId={}", taskId, cause);
        }
        addAssistantMessage(appId, task.getUserId(),
                cause instanceof GenerationException ? "生成失败：" + message : message, taskId);
        restoreAppStatus(appId);
        emitError(sink, code, message);
        taskService.markFailed(taskId, message);
    }

    private GenerationPlan plan(String requirement, Set<String> existingPaths,
                                GenerationSink sink, int[] usage) {
        ModelGateway.ModelReply reply = modelGateway.stream(
                GenerationPrompts.PLAN_SYSTEM,
                GenerationPrompts.planUser(requirement, existingPaths),
                chunk -> sink.delta("plan", chunk));
        addUsage(usage, reply);
        try {
            return codeProtocol.parsePlan(reply.content());
        } catch (GenerationException first) {
            ModelGateway.ModelReply repaired = modelGateway.stream(
                    GenerationPrompts.PLAN_SYSTEM,
                    GenerationPrompts.planRepair(reply.content()),
                    chunk -> sink.delta("plan", chunk));
            addUsage(usage, repaired);
            return codeProtocol.parsePlan(repaired.content());
        }
    }

    private String generateFile(String path, String basePrompt, Set<String> planned,
                                GenerationSink sink, int[] usage) {
        int retries = Math.max(0, appProperties.generation().maxFileRetries());
        List<String> errors = List.of();
        for (int attempt = 0; attempt <= retries; attempt++) {
            String prompt = attempt == 0 ? basePrompt : GenerationPrompts.retryUser(basePrompt, errors);
            ModelGateway.ModelReply reply = modelGateway.stream(
                    GenerationPrompts.FILE_SYSTEM,
                    prompt,
                    chunk -> sink.delta(path, chunk));
            addUsage(usage, reply);
            try {
                String code = codeProtocol.extractCode(reply.content(), FilePaths.extension(path));
                if (FilePaths.isHtml(path)) {
                    // 重复的 data-oid 由平台机械修复，检查之前就要处理掉
                    code = OidDeduplicator.dedupe(code);
                }
                errors = new ArrayList<>(staticChecker.checkFile(path, code));
                errors.addAll(staticChecker.checkRoot(path, code));
                errors.addAll(staticChecker.checkReferences(path, code, planned));
                if (errors.isEmpty()) {
                    return code;
                }
            } catch (GenerationException ex) {
                errors = List.of(ex.getMessage());
            }
            if (attempt == retries) {
                sink.check(false, errors);
                throw new GenerationException("CHECK_FAILED",
                        path + " 未通过检查：" + String.join("；", errors)
                                + "（已自动重试 " + retries + " 次仍未通过，可以补充说明后再发一次）");
            }
            // 让前端看到“检查未通过、正在重试”，而不是长时间沉默
            sink.check(false, errors);
            log.info("file check failed, retrying, path={}, errors={}", path, errors);
        }
        throw new GenerationException("CHECK_FAILED", path + " 未通过检查");
    }

    private static void addUsage(int[] usage, ModelGateway.ModelReply reply) {
        usage[0] += reply.promptTokens();
        usage[1] += reply.completionTokens();
    }

    private String requirementOf(GenerationTask task, App app) {
        return GenerationPrompts.requirement(app.getInitPrompt(),
                chatService.requirementOf(task.getId()),
                chatService.recentInstructions(app.getId(), task.getId(), 3));
    }

    /**
     * 重试时从被重试消息之前的版本开始，而不是当前文件树；
     * 普通生成与修改沿用当前文件树。
     */
    private Map<String, String> previousFilesFor(GenerationTask task, App app) {
        Integer baseVersionNo = baseVersionNo(task);
        if (baseVersionNo != null) {
            if (baseVersionNo <= 0) {
                return Map.of();
            }
            AppVersion base = versionService.find(app.getId(), baseVersionNo);
            return base == null ? Map.of() : versionService.snapshot(base);
        }
        return App.STATUS_READY.equals(app.getStatus())
                ? previousFiles(app.getId()) : Map.of();
    }

    private Integer baseVersionNo(GenerationTask task) {
        return payloadInt(task, "baseVersionNo");
    }

    /**
     * 重试成功后，把这条消息及其之后的版本作废、对话删除；失败时保持原样，用户还能继续用。
     */
    private void abandonRetried(GenerationTask task, Long appId, Integer newVersionNo) {
        Integer from = payloadInt(task, "abandonFromVersionNo");
        if (from == null) {
            return;
        }
        chatService.deleteBetweenVersions(appId, from, newVersionNo);
        versionService.abandonBetween(appId, from, newVersionNo);
    }

    private Integer payloadInt(GenerationTask task, String key) {
        String payload = task.getPayload();
        if (payload == null || payload.isBlank()) {
            return null;
        }
        JsonNode node = objectMapper.readTree(payload).get(key);
        return node == null || node.isNull() ? null : node.asInt();
    }

    private Map<String, String> previousFiles(Long appId) {
        Map<String, String> files = new LinkedHashMap<>();
        for (AppFile file : versionService.files(appId)) {
            files.put(file.getPath(), file.getContent());
        }
        return files;
    }

    /**
     * 修改时沿用上一版的文件：重新规划的清单如果漏了某个旧文件，也把它补回来，避免保存时被删掉。
     */
    private GenerationPlan includeExisting(GenerationPlan plan, Map<String, String> previous) {
        if (previous.isEmpty()) {
            return plan;
        }
        Set<String> planned = plan.files().stream()
                .map(GenerationPlan.FileSpec::path)
                .collect(Collectors.toSet());
        List<GenerationPlan.FileSpec> files = new ArrayList<>(plan.files());
        for (String path : previous.keySet()) {
            if (planned.add(path)) {
                files.add(new GenerationPlan.FileSpec(path, "沿用上一版，按修改要求调整"));
            }
        }
        return new GenerationPlan(files);
    }

    private String summary(Map<String, String> files, AppVersion version) {
        return "已生成 " + files.size() + " 个文件（" + String.join("、", files.keySet())
                + "），版本 v" + version.getVersionNo() + "。可以在右侧预览，也可以补充要求重新生成。";
    }

    private void addAssistantMessage(Long appId, Long userId, String content, Long taskId) {
        try {
            chatService.add(appId, userId, ChatMessage.ROLE_ASSISTANT,
                    content.length() > 500 ? content.substring(0, 500) : content, taskId);
        } catch (RuntimeException ex) {
            log.warn("failed to save chat message, taskId={}", taskId, ex);
        }
    }

    private void emitError(GenerationSink sink, String code, String message) {
        try {
            sink.error(code, message);
        } catch (ClientGoneException ignored) {
            // 连接已断开，没有可写出的地方
        }
    }

    private void restoreAppStatus(Long appId) {
        Long fileCount = appFileMapper.selectCount(
                Wrappers.<AppFile>query().eq("app_id", appId));
        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("status", fileCount != null && fileCount > 0
                        ? App.STATUS_READY : App.STATUS_FAILED));
    }
}
