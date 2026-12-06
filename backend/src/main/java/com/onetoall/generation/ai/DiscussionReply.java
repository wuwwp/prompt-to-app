package com.onetoall.generation.ai;

import com.onetoall.generation.dto.DiscussionVO;
import com.onetoall.generation.protocol.ModelJson;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 讨论回合的模型输出：继续问，或者确认生成。
 * 格式不对时由调用方用提示词让模型重写，不在代码里猜字段。
 */
public record DiscussionReply(String action, String reply, String brief, String instruction) {

    /** 严格按约定 JSON 解析；格式不合法返回 null，由调用方发起一次格式纠正。 */
    public static DiscussionReply parseOrNull(String raw, ObjectMapper mapper) {
        JsonNode root;
        try {
            root = mapper.readTree(ModelJson.object(raw));
        } catch (RuntimeException ex) {
            return null;
        }
        String action = ModelJson.text(root, "action");
        if (action == null || action.isBlank()) {
            return null;
        }
        String reply = ModelJson.text(root, "reply");
        String brief = ModelJson.text(root, "brief");
        String instruction = ModelJson.text(root, "instruction");
        boolean generate = DiscussionVO.ACTION_GENERATE.equalsIgnoreCase(action);
        String safeReply = StringUtils.hasText(reply) ? reply.trim()
                : (StringUtils.hasText(brief) ? brief.trim() : "我记下了，继续说。");
        String safeBrief = brief == null ? "" : brief.trim();
        String safeInstruction = StringUtils.hasText(instruction) ? instruction.trim()
                : safeBrief;
        return new DiscussionReply(
                generate ? DiscussionVO.ACTION_GENERATE : DiscussionVO.ACTION_DISCUSS,
                safeReply, safeBrief, safeInstruction);
    }

    /** 兜底只用于“两次都没按格式输出”：把原文当讨论内容，不猜任何字段。 */
    public static DiscussionReply plain(String raw) {
        String text = raw == null ? "" : raw.trim();
        return new DiscussionReply(DiscussionVO.ACTION_DISCUSS, text, "", "");
    }
}
