package com.onetoall.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.auth.dto.LoginRequest;
import com.onetoall.auth.dto.RegisterRequest;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerification;

    @Transactional
    public User register(RegisterRequest request) {
        emailVerification.consume(request.email(), request.verificationCode());
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String nickname = StringUtils.hasText(request.nickname())
                ? request.nickname() : email;
        return createAccount(email, request.password(), nickname, "user");
    }

    @Transactional
    public User createAccount(String account, String rawPassword, String nickname, String role) {
        Long exists = userMapper.selectCount(
                Wrappers.<User>lambdaQuery().eq(User::getAccount, account));
        if (exists != null && exists > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS", "账号已存在");
        }
        User user = new User();
        user.setAccount(account);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setNickname(nickname);
        user.setAvatarUrl("");
        user.setRole(role);
        user.setStatus(0);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS", "账号已存在");
        }
        return user;
    }

    public User login(LoginRequest request) {
        User user = userMapper.selectOne(
                Wrappers.<User>lambdaQuery().eq(User::getAccount, request.account()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "账号或密码错误");
        }
        assertEnabled(user);
        return user;
    }

    public User requireUser(Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw BusinessException.unauthorized();
        }
        assertEnabled(user);
        return user;
    }

    private static void assertEnabled(User user) {
        if (user.getStatus() != null && user.getStatus() != 0) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用");
        }
    }

    public static UserPrincipal principal(User user) {
        return new UserPrincipal(user.getId(), user.getAccount(), user.getRole());
    }
}
