package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.edit.CssRule;
import com.onetoall.generation.edit.DataOidIndex;
import com.onetoall.generation.edit.ElementPatch;
import com.onetoall.generation.edit.ElementPatchApplier;
import com.onetoall.generation.edit.ElementRange;
import com.onetoall.generation.edit.StyleRules;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.protocol.CodeProtocol;
import com.onetoall.generation.protocol.OidDeduplicator;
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

/**
 * 点选修改：按 oid 取源码区间，模型只返回新片段，平台负责替换与校验。
 * 片段非法、检查不通过或运行失败都不写版本，磁盘上的文件保持原样。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EditService {

    private static final int MAX_STYLE_RULES = 12;
    private static final int PATCH_ATTEMPTS = 2;

    private final AppMapper appMapper;
    private final AppFileMapper appFileMapper;
    private final TaskService taskService;
    private final VersionService versionService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;
    private final CodeProtocol codeProtocol;
    private final StaticChecker staticChecker;
    private final RuntimeChecker runtimeChecker;
    private final PreviewTokenService previewTokenService;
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
            taskService.updateProgress(taskId, 10);

            String oid = oidOf(task);
            Map<String, String> files = currentFiles(appId);
            if (files.isEmpty()) {
                throw new GenerationException("NO_FILES", "这个应用还没有可修改的内容");
            }
            ElementRange element = DataOidIndex.find(files, oid);
            if (element == null) {
                throw new GenerationException("ELEMENT_NOT_FOUND",
                        "页面上找不到这个元素，请刷新预览后重试");
            }
            List<CssRule> rules = StyleRules.forElement(files, element, MAX_STYLE_RULES);
            String instruction = chatService.requirementOf(taskId);
            if (instruction == null || instruction.isBlank()) {
                throw new GenerationException("EMPTY_INSTRUCTION", "缺少修改要求");
            }
            List<String> history = chatService.recentInstructions(appId, taskId, 3);

            ElementPatchApplier.Applied applied = normalize(
                    applyPatch(element, rules, files, instruction, history, sink, usage),
                    element.path());
            taskService.updateProgress(taskId, 60);

            List<String> errors = check(applied);
            if (!errors.isEmpty()) {
                sink.check(false, errors);
                throw new GenerationException("CHECK_FAILED", String.join("；", errors));
            }
            sink.check(true, List.of());

            RuntimeReport runtime = runtimeChecker.check(applied.files());
            sink.runtime(runtime);
            if (runtime.failed()) {
                throw new GenerationException("RUNTIME_CHECK_FAILED",
                        "页面运行检查未通过：" + String.join("；", runtime.errors()));
            }
            taskService.updateProgress(taskId, 90);

            for (String path : applied.changedFiles()) {
                sink.file(path, applied.files().get(path).getBytes(StandardCharsets.UTF_8).length);
            }
            AppVersion version = versionService.save(appId, task.getUserId(), taskId,
                    applied.files(), VersionService.SOURCE_EDIT);
            succeeded = true;
            addAssistantMessage(appId, task.getUserId(), summary(element, applied, version), taskId);
            chatService.attachVersion(taskId, version.getVersionNo());

            doneData = new LinkedHashMap<>();
            doneData.put("taskId", taskId);
            doneData.put("versionId", version.getId());
            doneData.put("versionNo", version.getVersionNo());
            doneData.put("previewUrl", previewTokenService.latestUrl(appId));
            doneData.put("fileCount", applied.files().size());
            doneData.put("changedFiles", applied.changedFiles());
            doneData.put("promptTokens", usage[0]);
            doneData.put("completionTokens", usage[1]);
            sink.done(doneData);
            taskService.markSucceeded(taskId, usage[0], usage[1]);
        } catch (ClientGoneException ex) {
            if (succeeded) {
                taskService.markSucceeded(taskId, usage[0], usage[1]);
                log.info("client gone after edit saved, taskId={}", taskId);
            } else {
                log.info("edit aborted, client gone, taskId={}", taskId);
                taskService.markFailed(taskId, "浏览器连接中断，修改已中止");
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
            fail(task, sink, "INTERNAL_ERROR", "修改失败，请稍后重试", ex);
        }
    }

    /**
     * 解析或替换失败时带错误重试一次；静态检查与运行检查失败不重试，直接让任务失败。
     */
    private ElementPatchApplier.Applied applyPatch(ElementRange element, List<CssRule> rules,
                                                   Map<String, String> files, String instruction,
                                                   List<String> history, GenerationSink sink,
                                                   int[] usage) {
        String repair = null;
        for (int attempt = 0; attempt < PATCH_ATTEMPTS; attempt++) {
            try {
                ElementPatch patch = requestPatch(element, rules, files, instruction, history,
                        sink, usage, repair);
                return ElementPatchApplier.apply(files, element, patch, rules);
            } catch (GenerationException ex) {
                repair = ex.getMessage();
                log.info("element patch rejected, oid={}, reason={}", element.oid(), repair);
            }
        }
        throw new GenerationException("PATCH_INVALID", "修改没有通过校验：" + repair);
    }

    private ElementPatch requestPatch(ElementRange element, List<CssRule> rules,
                                      Map<String, String> files, String instruction,
                                      List<String> history, GenerationSink sink, int[] usage,
                                      String repair) {
        String user = EditPrompts.user(instruction, element,
                element.fragment(files.get(element.path())), rules, files, history);
        if (repair != null) {
            user = EditPrompts.repairUser(user, repair);
        }
        ModelGateway.ModelReply reply = modelGateway.stream(EditPrompts.SYSTEM, user,
                chunk -> sink.delta(element.path(), chunk));
        usage[0] += reply.promptTokens();
        usage[1] += reply.completionTokens();
        return codeProtocol.parsePatch(reply.content());
    }

    /** 片段里复制元素时可能带出重复的 data-oid，先机械去重，别为这种错误再跑一轮模型。 */
    private static ElementPatchApplier.Applied normalize(ElementPatchApplier.Applied applied,
                                                         String htmlPath) {
        String html = applied.files().get(htmlPath);
        String deduped = OidDeduplicator.dedupe(html);
        if (deduped.equals(html)) {
            return applied;
        }
        Map<String, String> files = new LinkedHashMap<>(applied.files());
        files.put(htmlPath, deduped);
        return new ElementPatchApplier.Applied(files, applied.changedFiles());
    }

    private List<String> check(ElementPatchApplier.Applied applied) {
        List<String> errors = new ArrayList<>();
        for (String path : applied.changedFiles()) {
            errors.addAll(staticChecker.checkFile(path, applied.files().get(path)));
        }
        errors.addAll(staticChecker.checkProduct(applied.files()));
        return errors;
    }

    private String oidOf(GenerationTask task) {
        String payload = task.getPayload();
        if (payload == null || payload.isBlank()) {
            throw new GenerationException("INVALID_TASK", "任务缺少修改目标");
        }
        JsonNode node = objectMapper.readTree(payload);
        String oid = node.path("oid").asString("");
        if (oid.isBlank()) {
            throw new GenerationException("INVALID_TASK", "任务缺少修改目标");
        }
        return oid;
    }

    private Map<String, String> currentFiles(Long appId) {
        Map<String, String> files = new LinkedHashMap<>();
        for (AppFile file : versionService.files(appId)) {
            files.put(file.getPath(), file.getContent());
        }
        return files;
    }

    private void fail(GenerationTask task, GenerationSink sink, String code, String message,
                      Exception cause) {
        Long taskId = task.getId();
        if (cause instanceof GenerationException) {
            log.warn("edit failed, taskId={}, code={}, message={}", taskId, code, message);
        } else {
            log.error("edit crashed, taskId={}", taskId, cause);
        }
        addAssistantMessage(task.getAppId(), task.getUserId(),
                cause instanceof GenerationException ? "修改失败：" + message : message, taskId);
        restoreAppStatus(task.getAppId());
        try {
            sink.error(code, message);
        } catch (ClientGoneException ignored) {
            // 连接已断开，没有可写出的地方
        }
        taskService.markFailed(taskId, message);
    }

    private String summary(ElementRange element, ElementPatchApplier.Applied applied,
                           AppVersion version) {
        return "已修改 " + element.path() + " 里的 " + element.tag()
                + "（" + element.oid() + "）" + "，版本 v" + version.getVersionNo()
                + (applied.changedFiles().size() > 1 ? "，样式文件同步更新。" : "。");
    }

    private void addAssistantMessage(Long appId, Long userId, String content, Long taskId) {
        try {
            chatService.add(appId, userId, ChatMessage.ROLE_ASSISTANT,
                    content.length() > 500 ? content.substring(0, 500) : content, taskId);
        } catch (RuntimeException ex) {
            log.warn("failed to save chat message, taskId={}", taskId, ex);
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
