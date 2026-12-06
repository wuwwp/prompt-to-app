package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.service.AppService;
import com.onetoall.common.api.CursorPage;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.dto.MessageVO;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.mapper.ChatMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatMessageMapper chatMessageMapper;
    private final AppService appService;

    public PageResult<MessageVO> page(UserPrincipal principal, Long appId, Long cursor, int size) {
        appService.requireOwned(principal, appId);
        int limit = CursorPage.clamp(size);
        LambdaQueryWrapper<ChatMessage> query = Wrappers.lambdaQuery(ChatMessage.class)
                .eq(ChatMessage::getAppId, appId)
                .orderByDesc(ChatMessage::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(ChatMessage::getId, cursor);
        }
        List<ChatMessage> rows = chatMessageMapper.selectList(query);
        return CursorPage.of(rows, size, ChatMessage::getId, MessageVO::from);
    }

    public ChatMessage find(Long appId, Long messageId) {
        ChatMessage message = chatMessageMapper.selectById(messageId);
        if (message == null || !message.getAppId().equals(appId)) {
            return null;
        }
        return message;
    }

    public String requirementOf(Long taskId) {
        ChatMessage message = chatMessageMapper.selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getTaskId, taskId)
                .eq(ChatMessage::getRole, ChatMessage.ROLE_USER)
                .orderByAsc(ChatMessage::getId)
                .last("limit 1"));
        return message == null ? null : message.getContent();
    }

    public void add(Long appId, Long userId, String role, String content, Long taskId) {
        add(appId, userId, role, content, taskId, null);
    }

    public void add(Long appId, Long userId, String role, String content, Long taskId,
                    Integer versionNo) {
        addAndReturn(appId, userId, role, content, taskId, versionNo);
    }

    public ChatMessage addAndReturn(Long appId, Long userId, String role, String content,
                                    Long taskId, Integer versionNo) {
        ChatMessage message = new ChatMessage();
        message.setAppId(appId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setTaskId(taskId);
        message.setVersionNo(versionNo);
        return insert(message);
    }

    /** 讨论回合的助手消息：带上本轮 token、成本、模型与动作，便于按轮回看。 */
    public ChatMessage addAssistant(Long appId, Long userId, String content, int promptTokens,
                                    int completionTokens, java.math.BigDecimal cost,
                                    String model, String action) {
        ChatMessage message = new ChatMessage();
        message.setAppId(appId);
        message.setUserId(userId);
        message.setRole(ChatMessage.ROLE_ASSISTANT);
        message.setContent(content);
        message.setPromptTokens(promptTokens);
        message.setCompletionTokens(completionTokens);
        message.setCost(cost);
        message.setModel(model);
        message.setAction(action);
        return insert(message);
    }

    /** 新列在这里统一填默认值，新增消息类型不用重复记一遍。 */
    private ChatMessage insert(ChatMessage message) {
        if (message.getPromptTokens() == null) {
            message.setPromptTokens(0);
            message.setCompletionTokens(0);
            message.setCost(java.math.BigDecimal.ZERO);
            message.setModel("");
            message.setAction("");
        }
        chatMessageMapper.insert(message);
        return message;
    }

    /** 对话里已经保存的用户消息绑到任务上，任务成功后随 attachVersion 一起挂版本。 */
    public void bindTask(Long messageId, Long taskId) {
        chatMessageMapper.update(null, Wrappers.<ChatMessage>lambdaUpdate()
                .eq(ChatMessage::getId, messageId)
                .set(ChatMessage::getTaskId, taskId));
    }

    /** 讨论上下文：最近若干条消息，按时间正序返回。 */
    public List<ChatMessage> recent(Long appId, int limit) {
        List<ChatMessage> rows = chatMessageMapper.selectList(Wrappers.<ChatMessage>lambdaQuery()
                .select(ChatMessage::getRole, ChatMessage::getContent)
                .eq(ChatMessage::getAppId, appId)
                .orderByDesc(ChatMessage::getId)
                .last("limit " + Math.max(1, limit)));
        List<ChatMessage> result = new ArrayList<>();
        for (int i = rows.size() - 1; i >= 0; i--) {
            result.add(rows.get(i));
        }
        return result;
    }

    /** 任务成功后把它的提问与回复挂到产出的版本上，供回滚清理与重试定位。 */
    public void attachVersion(Long taskId, Integer versionNo) {
        chatMessageMapper.update(null, Wrappers.<ChatMessage>lambdaUpdate()
                .eq(ChatMessage::getTaskId, taskId)
                .set(ChatMessage::getVersionNo, versionNo));
    }

    /** 回滚时丢弃目标版本之后的对话，聊天记录与当前代码保持一致。 */
    public void deleteAfterVersion(Long appId, Integer versionNo) {
        chatMessageMapper.delete(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getAppId, appId)
                .gt(ChatMessage::getVersionNo, versionNo));
    }

    /** 重新发送时立刻删除这条消息及其之后的对话，新的提问随后单独写入。 */
    public void deleteAfterMessage(Long appId, Long messageId) {
        chatMessageMapper.delete(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getAppId, appId)
                .ge(ChatMessage::getId, messageId));
    }

    /** 最近的用户要求，按时间正序返回，不含当前任务自己的那条。 */
    public List<String> recentInstructions(Long appId, Long excludeTaskId, int limit) {
        List<ChatMessage> rows = chatMessageMapper.selectList(Wrappers.<ChatMessage>lambdaQuery()
                .select(ChatMessage::getContent)
                .eq(ChatMessage::getAppId, appId)
                .eq(ChatMessage::getRole, ChatMessage.ROLE_USER)
                .ne(excludeTaskId != null, ChatMessage::getTaskId, excludeTaskId)
                .orderByDesc(ChatMessage::getId)
                .last("limit " + Math.max(0, limit)));
        List<String> result = new ArrayList<>();
        for (int i = rows.size() - 1; i >= 0; i--) {
            result.add(rows.get(i).getContent());
        }
        return result;
    }
}
