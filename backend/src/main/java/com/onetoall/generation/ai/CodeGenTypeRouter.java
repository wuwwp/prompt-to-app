package com.onetoall.generation.ai;

import com.onetoall.app.entity.App;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 新建应用时决定产物模式；已有应用沿用数据库里的 gen_type。
 * 路由单独调用一次，失败时保守退回 static，不影响生成主流程。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodeGenTypeRouter {

    private final ModelGateway modelGateway;

    public record Route(String mode, int promptTokens, int completionTokens, String model) {
    }

    public Route route(String requirement) {
        ModelGateway.ModelReply reply = modelGateway.complete(
                RoutingPrompts.SYSTEM, RoutingPrompts.user(requirement), ReasoningStage.PLAN);
        String text = reply.content() == null ? "" : reply.content().trim().toLowerCase(Locale.ROOT);
        String mode = text.contains("vue") ? App.GEN_TYPE_VUE : App.GEN_TYPE_STATIC;
        if (!text.contains("vue") && !text.contains("static")) {
            log.warn("mode router returned unexpected text, falling back to static: {}", text);
        }
        return new Route(mode, reply.promptTokens(), reply.completionTokens(), reply.model());
    }
}
