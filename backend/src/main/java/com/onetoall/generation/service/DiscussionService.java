package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.app.service.AppService;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.DiscussionPrompts;
import com.onetoall.generation.ai.DiscussionReply;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ReasoningStage;
import com.onetoall.generation.dto.DiscussionRequest;
import com.onetoall.generation.dto.DiscussionVO;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.guard.InputGuard;
import com.onetoall.quota.service.QuotaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 对话式需求梳理：一轮用户消息 → 模型判断继续讨论还是可以生成。
 * 讨论按轮预扣积分；模型只输出大白话，技术细节留在平台内部。
 */
@Service
@RequiredArgsConstructor
public class DiscussionService {

    private final AppService appService;
    private final AppMapper appMapper;
    private final ChatService chatService;
    private final TaskService taskService;
    private final ModelGateway modelGateway;
    private final QuotaService quotaService;
    private final InputGuard inputGuard;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    public DiscussionVO discuss(UserPrincipal principal, Long appId,
                                DiscussionRequest request) {
        App app = appService.requireOwned(principal, appId);
        String message = request.message() == null ? "" : request.message().trim();
        if (!StringUtils.hasText(message)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_MESSAGE", "先说说你想做什么");
        }
        inputGuard.check(message);
        GenerationTask active = taskService.activeTask(appId);
        if (active != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "TASK_IN_PROGRESS",
                    "这个应用还有任务没结束，等它完成再继续讨论");
        }

        boolean hasFiles = App.STATUS_READY.equals(app.getStatus());
        List<String> context = recentContext(appId);
        // 先预扣再落消息：余额不足时用户看到的是一条明确的配额提示，不会留下半轮对话
        int reserved = quotaService.reserveDiscussion(principal.id());
        try {
            ChatMessage userMessage = chatService.addAndReturn(appId, principal.id(),
                    ChatMessage.ROLE_USER, message, null, null);
            ModelGateway.ModelReply reply = modelGateway.complete(
                    DiscussionPrompts.SYSTEM,
                    DiscussionPrompts.user(app.getInitPrompt(), app.getRequirementBrief(),
                            hasFiles, context, message),
                    ReasoningStage.DISCUSSION);
            int promptTokens = reply.promptTokens();
            int completionTokens = reply.completionTokens();
            String model = reply.model();
            DiscussionReply outcome = DiscussionReply.parseOrNull(reply.content(), objectMapper);
            if (outcome == null) {
                // 格式不对时让模型按约定重写一次，不在代码里猜字段
                ModelGateway.ModelReply repaired = modelGateway.complete(
                        DiscussionPrompts.SYSTEM,
                        DiscussionPrompts.repairJson(reply.content()),
                        ReasoningStage.DISCUSSION);
                promptTokens += repaired.promptTokens();
                completionTokens += repaired.completionTokens();
                if (repaired.model() != null && !repaired.model().isBlank()) {
                    model = repaired.model();
                }
                outcome = DiscussionReply.parseOrNull(repaired.content(), objectMapper);
                if (outcome == null) {
                    outcome = DiscussionReply.plain(repaired.content());
                }
            }
            // 新建应用必须有需求简报；已有应用的修改不拿一句“好的”覆盖原简报
            if (DiscussionVO.ACTION_GENERATE.equals(outcome.action())
                    && (!hasFiles || StringUtils.hasText(outcome.brief()))) {
                String fallback = StringUtils.hasText(outcome.instruction())
                        ? outcome.instruction() : outcome.reply();
                saveBrief(appId, outcome.brief(), fallback);
            }
            ChatMessage assistant = chatService.addAssistant(appId, principal.id(),
                    outcome.reply(), promptTokens, completionTokens,
                    cost(promptTokens, completionTokens), model, outcome.action());
            quotaService.settleDiscussion(principal.id(), reserved,
                    promptTokens, completionTokens);
            return new DiscussionVO(outcome.reply(), outcome.action(), outcome.instruction(),
                    userMessage.getId(), assistant.getId());
        } catch (RuntimeException ex) {
            quotaService.refundDiscussion(principal.id(), reserved);
            throw ex;
        }
    }

    private void saveBrief(Long appId, String brief, String fallback) {
        String value = StringUtils.hasText(brief) ? brief
                : (StringUtils.hasText(fallback) ? fallback : "");
        if (!StringUtils.hasText(value)) {
            throw new GenerationException("BRIEF_EMPTY", "需求总结为空，请再说明一下要做什么");
        }
        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("requirement_brief", value));
    }

    private List<String> recentContext(Long appId) {
        int limit = Math.max(1, properties.discuss().historyLimit());
        List<String> rows = new ArrayList<>();
        for (ChatMessage message : chatService.recent(appId, limit)) {
            rows.add(("assistant".equals(message.getRole()) ? "应用：" : "用户：")
                    + message.getContent());
        }
        return rows;
    }

    private BigDecimal cost(int promptTokens, int completionTokens) {
        AppProperties.Metrics prices = properties.metrics();
        return com.onetoall.metrics.TokenCost.estimate(
                prices == null ? null : prices.inputPricePer1k(),
                prices == null ? null : prices.outputPricePer1k(),
                promptTokens, completionTokens);
    }
}
