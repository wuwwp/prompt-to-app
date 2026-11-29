package com.onetoall.admin.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.auth.dto.UserVO;
import com.onetoall.common.api.CursorPage;
import com.onetoall.common.api.PageResult;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserMapper userMapper;

    public PageResult<UserVO> page(Long cursor, int size) {
        int limit = CursorPage.clamp(size);
        var query = Wrappers.<User>lambdaQuery()
                .select(User::getId, User::getAccount, User::getNickname,
                        User::getAvatarUrl, User::getRole)
                .orderByDesc(User::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(User::getId, cursor);
        }
        List<User> rows = userMapper.selectList(query);
        return CursorPage.of(rows, size, User::getId, UserVO::from);
    }
}
