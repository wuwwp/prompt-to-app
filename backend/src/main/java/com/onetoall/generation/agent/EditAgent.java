package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.ai.ModelGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * 编辑工具循环：模型每一步返回一个动作，平台在内存工作区执行，再把结果交回模型。
 * 步数与总时长都有硬上限；模型不 finish 或不合法都视为未完成。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EditAgent {

    private static final int MAX_OBSERVATION_CHARS = 2_000;

    private final ModelGateway modelGateway;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    public record Request(String instruction, String selector, String tag, String text,
                          String pagePath, Map<String, String> files, List<String> history) {
    }

    public record Result(Map<String, String> files, List<String> changedFiles, int steps,
                         int promptTokens, int completionTokens, String stopReason) {
    }

    public Result run(Request request, IntConsumer onProgress) {
        EditWorkspace workspace = new EditWorkspace(request.files());
        StringBuilder transcript = new StringBuilder();
        int steps = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        long deadline = System.currentTimeMillis() + properties.edit().maxSeconds() * 1000L;
        int maxSteps = Math.max(1, properties.edit().maxSteps());
        String stopReason = "steps";

        while (steps < maxSteps && System.currentTimeMillis() < deadline) {
            steps++;
            String user = EditPrompts.user(request.instruction(), request.selector(),
                    request.tag(), request.text(), request.pagePath(), request.history(),
                    transcript.toString());
            ModelGateway.ModelReply reply = modelGateway.stream(EditPrompts.SYSTEM, user,
                    chunk -> {
                    });
            promptTokens += reply.promptTokens();
            completionTokens += reply.completionTokens();

            EditAction action;
            try {
                action = EditActionParser.parse(reply.content(), objectMapper);
            } catch (RuntimeException ex) {
                transcript.append("\n第 ").append(steps).append(" 步\n")
                        .append("动作不合法：").append(ex.getMessage()).append('\n');
                onProgress.accept(steps);
                continue;
            }

            String observation = execute(workspace, action);
            transcript.append("\n第 ").append(steps).append(" 步\n")
                    .append("动作：").append(action).append('\n')
                    .append("结果：").append(trim(observation)).append('\n');
            onProgress.accept(steps);

            if (EditAction.FINISH.equals(action.action())) {
                stopReason = "finish";
                break;
            }
        }
        if (!"finish".equals(stopReason) && System.currentTimeMillis() >= deadline) {
            stopReason = "timeout";
        }
        return new Result(workspace.files(), workspace.changedFiles(), steps,
                promptTokens, completionTokens, stopReason);
    }

    private String execute(EditWorkspace workspace, EditAction action) {
        return switch (action.action()) {
            case EditAction.LIST_FILES -> workspace.list(action.dir());
            case EditAction.READ_FILE -> workspace.read(action.path());
            case EditAction.SEARCH -> workspace.search(action.path(), action.dir(), action.query());
            case EditAction.REPLACE_IN_FILE -> workspace.replace(action.path(), action.search(),
                    action.replace());
            case EditAction.WRITE_FILE -> workspace.write(action.path(), action.content());
            case EditAction.FINISH -> workspace.finish();
            default -> "未知动作：" + action.action();
        };
    }

    private static String trim(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > MAX_OBSERVATION_CHARS
                ? text.substring(0, MAX_OBSERVATION_CHARS) + "…" : text;
    }
}
