package com.onetoall.admin.controller;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.auth.dto.UserVO;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.api.PageResult;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private static final int MAX_PAGE_SIZE = 50;

    private final UserMapper userMapper;

    @GetMapping("/users")
    public ApiResponse<PageResult<UserVO>> users(@RequestParam(required = false) Long cursor,
                                                 @RequestParam(defaultValue = "20") int size) {
        int limit = Math.clamp(size, 1, MAX_PAGE_SIZE);
        var query = Wrappers.<User>lambdaQuery()
                .orderByDesc(User::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(User::getId, cursor);
        }
        List<User> rows = userMapper.selectList(query);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = rows.subList(0, limit);
        }
        String nextCursor = hasMore ? String.valueOf(rows.get(rows.size() - 1).getId()) : null;
        return ApiResponse.ok(new PageResult<>(rows.stream().map(UserVO::from).toList(), nextCursor));
    }
}
