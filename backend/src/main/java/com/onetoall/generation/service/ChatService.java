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

    public String requirementOf(Long taskId) {
        ChatMessage message = chatMessageMapper.selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getTaskId, taskId)
                .eq(ChatMessage::getRole, ChatMessage.ROLE_USER)
                .orderByAsc(ChatMessage::getId)
                .last("limit 1"));
        return message == null ? null : message.getContent();
    }

    public void add(Long appId, Long userId, String role, String content, Long taskId) {
        ChatMessage message = new ChatMessage();
        message.setAppId(appId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setTaskId(taskId);
        chatMessageMapper.insert(message);
    }
}
