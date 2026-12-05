package com.onetoall.quota.controller;

import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.quota.dto.QuotaVO;
import com.onetoall.quota.service.QuotaService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class QuotaController {

    private final QuotaService quotaService;

    @GetMapping("/api/quota/me")
    public ApiResponse<QuotaVO> me() {
        return ApiResponse.ok(quotaService.view(SecurityUtils.current().id()));
    }
}
