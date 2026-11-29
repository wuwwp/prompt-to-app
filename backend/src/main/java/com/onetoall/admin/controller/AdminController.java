package com.onetoall.admin.controller;

import com.onetoall.admin.service.AdminUserService;
import com.onetoall.auth.dto.UserVO;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.api.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminUserService adminUserService;

    @GetMapping("/users")
    public ApiResponse<PageResult<UserVO>> users(@RequestParam(required = false) Long cursor,
                                                 @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(adminUserService.page(cursor, size));
    }
}
