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
        ChatMessage message = new ChatMessage();
        message.setAppId(appId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setTaskId(taskId);
        message.setVersionNo(versionNo);
        chatMessageMapper.insert(message);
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

    /** 重试成功后，被放弃的 [from, to) 区间内的对话；不含刚生成的新版本。 */
    public void deleteBetweenVersions(Long appId, Integer fromVersionNo, Integer toVersionNo) {
        chatMessageMapper.delete(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getAppId, appId)
                .ge(ChatMessage::getVersionNo, fromVersionNo)
                .lt(ChatMessage::getVersionNo, toVersionNo));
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
