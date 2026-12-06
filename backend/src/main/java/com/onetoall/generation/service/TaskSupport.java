package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.mapper.AppFileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生成与点选修改共用的收尾动作：读当前文件树、写助手消息、失败后恢复应用状态。
 * 放在一处，避免两条链路各写一份、改一条忘另一条。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskSupport {

    private static final int MAX_ASSISTANT_CHARS = 500;

    private final AppMapper appMapper;
    private final AppFileMapper appFileMapper;
    private final VersionService versionService;
    private final ChatService chatService;

    public Map<String, String> files(Long appId) {
        Map<String, String> files = new LinkedHashMap<>();
        for (AppFile file : versionService.files(appId)) {
            files.put(file.getPath(), file.getContent());
        }
        return files;
    }

    /** 只读某个前缀下的文件；Vue 应用只取 source/，不加载 dist 大文件。 */
    public Map<String, String> filesUnder(Long appId, String prefix) {
        Map<String, String> files = new LinkedHashMap<>();
        for (AppFile file : appFileMapper.selectList(Wrappers.<AppFile>lambdaQuery()
                .select(AppFile::getPath, AppFile::getContent)
                .eq(AppFile::getAppId, appId)
                .likeRight(AppFile::getPath, prefix)
                .orderByAsc(AppFile::getPath))) {
            files.put(file.getPath(), file.getContent());
        }
        return files;
    }

    public void addAssistant(Long appId, Long userId, String content, Long taskId) {
        String trimmed = content.length() > MAX_ASSISTANT_CHARS
                ? content.substring(0, MAX_ASSISTANT_CHARS) : content;
        try {
            chatService.add(appId, userId, ChatMessage.ROLE_ASSISTANT, trimmed, taskId);
        } catch (RuntimeException ex) {
            log.warn("failed to save chat message, taskId={}", taskId, ex);
        }
    }

    public void restoreAppStatus(Long appId) {
        Long fileCount = appFileMapper.selectCount(
                Wrappers.<AppFile>query().eq("app_id", appId));
        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("status", fileCount != null && fileCount > 0
                        ? App.STATUS_READY : App.STATUS_FAILED));
    }
}
