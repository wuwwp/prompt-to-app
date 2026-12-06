package com.onetoall.generation.controller;

import com.onetoall.app.service.AppService;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.dto.DiscussionRequest;
import com.onetoall.generation.dto.DiscussionVO;
import com.onetoall.generation.dto.FileVO;
import com.onetoall.generation.dto.MessageVO;
import com.onetoall.generation.dto.VersionDiffVO;
import com.onetoall.generation.dto.VersionVO;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.service.ChatService;
import com.onetoall.generation.service.DiscussionService;
import com.onetoall.generation.service.VersionDiffService;
import com.onetoall.generation.service.VersionService;
import com.onetoall.ratelimit.RateLimit;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/apps/{appId}")
@RequiredArgsConstructor
public class AppContentController {

    private final AppService appService;
    private final ChatService chatService;
    private final DiscussionService discussionService;
    private final VersionService versionService;
    private final VersionDiffService versionDiffService;
    private final PreviewTokenService previewTokenService;

    @GetMapping("/files")
    public ApiResponse<List<FileVO>> files(@PathVariable Long appId) {
        appService.requireOwned(SecurityUtils.current(), appId);
        return ApiResponse.ok(versionService.files(appId).stream().map(FileVO::from).toList());
    }

    /** 对话式需求梳理：一轮一问，AI 判断继续聊还是可以开始生成。 */
    @RateLimit("discuss")
    @PostMapping("/discussion")
    public ApiResponse<DiscussionVO> discuss(@PathVariable Long appId,
                                             @Valid @RequestBody DiscussionRequest request) {
        return ApiResponse.ok(discussionService.discuss(SecurityUtils.current(), appId, request));
    }

    @GetMapping("/messages")
    public ApiResponse<PageResult<MessageVO>> messages(@PathVariable Long appId,
                                                       @RequestParam(required = false) Long cursor,
                                                       @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(chatService.page(SecurityUtils.current(), appId, cursor, size));
    }

    @GetMapping("/versions")
    public ApiResponse<List<VersionVO>> versions(@PathVariable Long appId) {
        appService.requireOwned(SecurityUtils.current(), appId);
        return ApiResponse.ok(versionService.list(appId));
    }

    @GetMapping("/versions/{versionNo}/diff")
    public ApiResponse<VersionDiffVO> diff(@PathVariable Long appId,
                                           @PathVariable Integer versionNo,
                                           @RequestParam(required = false) Integer base) {
        appService.requireOwned(SecurityUtils.current(), appId);
        return ApiResponse.ok(versionDiffService.diff(appId, versionNo, base));
    }

    /** 回滚产生新版本，历史版本保持可访问。 */
    @PostMapping("/versions/{versionNo}/rollback")
    public ApiResponse<Map<String, Object>> rollback(@PathVariable Long appId,
                                                     @PathVariable Integer versionNo) {
        UserPrincipal principal = SecurityUtils.current();
        appService.requireOwned(principal, appId);
        AppVersion version = versionService.rollback(appId, principal.id(), versionNo);
        chatService.deleteAfterVersion(appId, versionNo);
        chatService.add(appId, principal.id(), ChatMessage.ROLE_ASSISTANT,
                "已回滚到 v" + versionNo + "，生成 v" + version.getVersionNo() + "。",
                null, version.getVersionNo());
        return ApiResponse.ok(Map.of(
                "versionId", version.getId(),
                "versionNo", version.getVersionNo(),
                "fileCount", version.getFileCount(),
                "previewUrl", previewTokenService.latestUrl(appId)));
    }

    @GetMapping("/preview")
    public ApiResponse<Map<String, Object>> preview(@PathVariable Long appId) {
        appService.requireOwned(SecurityUtils.current(), appId);
        AppVersion latest = versionService.latest(appId);
        if (latest == null) {
            throw BusinessException.notFound("还没有生成内容");
        }
        return ApiResponse.ok(Map.of(
                "versionId", latest.getId(),
                "versionNo", latest.getVersionNo(),
                "fileCount", latest.getFileCount(),
                "previewUrl", previewTokenService.latestUrl(appId)));
    }
}
