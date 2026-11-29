package com.onetoall.app.controller;

import com.onetoall.app.dto.AppCreateRequest;
import com.onetoall.app.dto.AppUpdateRequest;
import com.onetoall.app.dto.AppVO;
import com.onetoall.app.service.AppService;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/apps")
@RequiredArgsConstructor
public class AppController {

    private final AppService appService;

    @GetMapping
    public ApiResponse<PageResult<AppVO>> page(@RequestParam(required = false) Long cursor,
                                               @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(appService.page(SecurityUtils.current(), cursor, size));
    }

    @PostMapping
    public ApiResponse<AppVO> create(@Valid @RequestBody AppCreateRequest request) {
        return ApiResponse.ok(appService.create(SecurityUtils.current(), request));
    }

    @GetMapping("/{id}")
    public ApiResponse<AppVO> get(@PathVariable Long id) {
        return ApiResponse.ok(appService.get(SecurityUtils.current(), id));
    }

    @PatchMapping("/{id}")
    public ApiResponse<AppVO> update(@PathVariable Long id,
                                     @Valid @RequestBody AppUpdateRequest request) {
        return ApiResponse.ok(appService.update(SecurityUtils.current(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        appService.delete(SecurityUtils.current(), id);
        return ApiResponse.ok();
    }
}
