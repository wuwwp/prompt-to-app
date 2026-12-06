package com.onetoall.deploy.controller;

import com.onetoall.app.entity.App;
import com.onetoall.app.service.AppService;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.deploy.dto.DeployRequest;
import com.onetoall.deploy.dto.DeployVO;
import com.onetoall.deploy.service.DeployService;
import com.onetoall.deploy.service.VersionArchive;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.service.VersionService;
import com.onetoall.ratelimit.RateLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/apps/{appId}")
@RequiredArgsConstructor
public class DeployController {

    private final AppService appService;
    private final DeployService deployService;
    private final VersionService versionService;
    private final VersionArchive versionArchive;

    @RateLimit("publish")
    @PostMapping("/deploy")
    public ApiResponse<DeployVO> deploy(@PathVariable Long appId,
                                        @RequestBody(required = false) DeployRequest request) {
        UserPrincipal principal = SecurityUtils.current();
        appService.requireOwned(principal, appId);
        if (request == null || request.versionId() == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "请选择要部署的版本");
        }
        return ApiResponse.ok(deployService.deploy(appId, principal.id(), request.versionId()));
    }

    @GetMapping("/deploys")
    public ApiResponse<List<DeployVO>> list(@PathVariable Long appId) {
        App app = appService.requireOwned(SecurityUtils.current(), appId);
        return ApiResponse.ok(deployService.list(app));
    }

    /** 下线只清掉当前发布，地址保留；重新发布即可恢复。 */
    @PostMapping("/offline")
    public ApiResponse<Void> offline(@PathVariable Long appId) {
        App app = appService.requireOwned(SecurityUtils.current(), appId);
        deployService.offline(app);
        return ApiResponse.ok();
    }

    /** 下载纯净源码；每个版本一份，应用归属在入口校验一次。 */
    @GetMapping("/versions/{versionNo}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long appId,
                                           @PathVariable Integer versionNo) {
        App app = appService.requireOwned(SecurityUtils.current(), appId);
        AppVersion version = versionService.find(appId, versionNo);
        if (version == null) {
            throw BusinessException.notFound("版本不存在");
        }
        VersionArchive.Archive archive = versionArchive.build(version, app);
        String disposition = ContentDisposition.attachment()
                .filename(archive.filename(), StandardCharsets.UTF_8)
                .build().toString();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(archive.content());
    }
}
