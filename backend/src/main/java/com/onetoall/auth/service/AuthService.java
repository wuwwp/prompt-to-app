package com.onetoall.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.auth.dto.LoginRequest;
import com.onetoall.auth.dto.RegisterRequest;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public User register(RegisterRequest request) {
        Long exists = userMapper.selectCount(
                Wrappers.<User>lambdaQuery().eq(User::getAccount, request.account()));
        if (exists != null && exists > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS", "账号已存在");
        }
        User user = new User();
        user.setAccount(request.account());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setNickname(StringUtils.hasText(request.nickname()) ? request.nickname() : request.account());
        user.setAvatarUrl("");
        user.setRole("user");
        user.setStatus(0);
        userMapper.insert(user);
        return user;
    }

    public User login(LoginRequest request) {
        User user = userMapper.selectOne(
                Wrappers.<User>lambdaQuery().eq(User::getAccount, request.account()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "账号或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() != 0) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用");
        }
        return user;
    }

    public User requireUser(Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw BusinessException.unauthorized();
        }
        if (user.getStatus() != null && user.getStatus() != 0) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用");
        }
        return user;
    }

    public static UserPrincipal principal(User user) {
        return new UserPrincipal(user.getId(), user.getAccount(), user.getRole());
    }
}
