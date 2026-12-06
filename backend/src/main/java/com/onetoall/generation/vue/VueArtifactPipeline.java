package com.onetoall.generation.vue;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.common.exception.TaskCanceledException;
import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.agent.EditAgent;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Vue 产物的构建、运行检查与修复循环，生成和编辑共用一份。
 * 静态检查、路由契约、构建、运行检查任一失败都把错误交回模型，模型自己读源码修正，最多修两轮；
 * 构建失败前先跑契约检查，让“跳转到不存在的路由”这类跨文件错误在模型还带着上下文时就被指出。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VueArtifactPipeline {

    private final VueBuildService buildService;
    private final EditAgent editAgent;
    private final RuntimeChecker runtimeChecker;
    private final StaticChecker staticChecker;
    private final RuntimeCheckProperties runtimeCheckProperties;

    public record Request(String requirement, Map<String, String> sources,
                          GenerationSink sink, BooleanSupplier canceled,
                          IntConsumer onProgress) {
    }

    public record Result(Map<String, String> files, int steps, int rounds,
                         int promptTokens, int completionTokens, String model) {
    }

    /** 带着已用步数与修复轮数失败，任务记录里才能看出这次卡在第几步。 */
    public static final class Failed extends GenerationException {

        private final int steps;
        private final int rounds;

        Failed(String code, String message, int steps, int rounds) {
            super(code, message);
            this.steps = steps;
            this.rounds = rounds;
        }

        public int steps() {
            return steps;
        }

        public int rounds() {
            return rounds;
        }
    }

    public Result run(Request request) {
        Map<String, String> sources = request.sources();
        List<String> errors = checkSources(sources);
        request.sink().check(errors.isEmpty(), errors);

        int steps = 0;
        int rounds = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        String model = "";
        int maxRounds = Math.max(0, runtimeCheckProperties.maxRepairRounds());
        if (!errors.isEmpty() && maxRounds == 0) {
            throw new Failed("CHECK_FAILED", String.join("；", errors), steps, rounds);
        }
        BuildCache builds = new BuildCache();

        while (true) {
            if (errors.isEmpty()) {
                VueBuildService.BuildResult built = builds.get(sources);
                if (built == null) {
                    try {
                        built = buildService.build(sources);
                        builds.put(sources, built);
                    } catch (GenerationException ex) {
                        if (!isBuildFailure(ex)) {
                            throw ex;
                        }
                        errors = List.of(ex.getMessage());
                        log.warn("Vue build failed, sources={}, errors={}", sources.size(), errors);
                    }
                }
                if (built != null) {
                    Map<String, String> files = VueFiles.combine(built, sources);
                    RuntimeReport runtime = runtimeChecker.check(files,
                            RouteContract.runtimePaths(sources));
                    request.sink().runtime(runtime);
                    if (!runtime.failed()) {
                        return new Result(files, steps, rounds, promptTokens, completionTokens,
                                model);
                    }
                    errors = runtime.errors();
                }
            }
            if (rounds >= maxRounds) {
                throw new Failed("VUE_BUILD_FAILED",
                        "Vue 产物检查未通过：" + String.join("；", errors)
                                + "（已自动修复 " + rounds + " 轮仍未通过）", steps, rounds);
            }
            if (request.canceled() != null && request.canceled().getAsBoolean()) {
                throw new TaskCanceledException();
            }
            rounds++;
            EditAgent.Result repair = editAgent.runVueRepair(request.requirement(), sources,
                    errors, request.canceled(), files -> verify(files, builds),
                    request.onProgress(), buildService.agentTools());
            steps += repair.steps();
            promptTokens += repair.promptTokens();
            completionTokens += repair.completionTokens();
            if (repair.model() != null && !repair.model().isBlank()) {
                model = repair.model();
            }
            // 没来得及 finish 也保留已做的修改，下一轮继续构建；轮数与步数仍有硬上限
            sources = repair.files();
            if ("canceled".equals(repair.stopReason())) {
                throw new TaskCanceledException();
            }
            if (!"finish".equals(repair.stopReason())) {
                log.warn("Vue repair stopped early: reason={}, steps={}, errors={}",
                        repair.stopReason(), repair.steps(), errors);
                if (rounds >= maxRounds) {
                    request.sink().check(false, repair.errors());
                    throw new Failed("VUE_BUILD_FAILED",
                            "Vue 构建失败，自动修复没有完成（"
                                    + stopReasonText(repair.stopReason()) + "）："
                                    + String.join("；", errors), steps, rounds);
                }
            }
            errors = checkSources(sources);
            request.sink().check(errors.isEmpty(), errors);
        }
    }

    /**
     * 修复循环里的检查：确定性检查通过后再真构建一次。
     * 模型每次调用 finish 都能看到编译器的最新错误，而不是一整轮修复只换回一次反馈；
     * 构建成功的结果缓存起来，回到外层循环时同一份源码不必再编一遍。
     */
    private List<String> verify(Map<String, String> sources, BuildCache builds) {
        List<String> errors = new ArrayList<>(checkSources(sources));
        if (!errors.isEmpty()) {
            return errors;
        }
        try {
            builds.put(sources, buildService.build(sources));
        } catch (GenerationException ex) {
            if (!isBuildFailure(ex)) {
                throw ex;
            }
            return List.of(ex.getMessage());
        }
        return List.of();
    }

    private static String stopReasonText(String reason) {
        return switch (reason) {
            case "steps" -> "步数用尽";
            case "timeout" -> "超时";
            case "canceled" -> "已取消";
            case "check_failed" -> "检查未通过";
            case "error" -> "模型调用失败";
            default -> reason;
        };
    }

    /** 只保留最近一次构建结果：修复循环里刚编过的源码，外层循环直接复用。 */
    private static final class BuildCache {

        private Map<String, String> sources;
        private VueBuildService.BuildResult result;

        VueBuildService.BuildResult get(Map<String, String> current) {
            return current.equals(sources) ? result : null;
        }

        void put(Map<String, String> current, VueBuildService.BuildResult value) {
            sources = current;
            result = value;
        }
    }

    private static boolean isBuildFailure(GenerationException ex) {
        return "VUE_BUILD_FAILED".equals(ex.getCode())
                || "VUE_BUILD_TIMEOUT".equals(ex.getCode());
    }

    /** 交给模型的检查：交付与安全项 + 路由与跳转契约，都是确定性判断，不含风格偏好。 */
    List<String> checkSources(Map<String, String> sources) {
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            errors.addAll(staticChecker.checkFile(entry.getKey(), entry.getValue()));
            errors.addAll(staticChecker.checkReferences(entry.getKey(), entry.getValue(),
                    sources.keySet()));
        }
        if (!sources.containsKey("src/App.vue")
                || !sources.containsKey("src/router/index.ts")) {
            errors.add("缺少入口文件 src/App.vue 或 src/router/index.ts");
        }
        errors.addAll(RouteContract.check(sources));
        return errors;
    }
}
