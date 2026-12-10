package com.onetoall.auth.service;

import com.onetoall.auth.dto.LoginRequest;
import com.onetoall.auth.dto.RegisterRequest;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final AuthService authService = new AuthService(userMapper, encoder, verification);

    @Test
    void duplicateAccountIsRejected() {
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> authService.register(new RegisterRequest("alice@example.com", "123456", "12345678", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("账号已存在");
    }

    @Test
    void registerHashesPasswordAndStoresUser() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.insert(any(User.class))).thenReturn(1);

        User user = authService.register(new RegisterRequest("alice@example.com", "123456", "12345678", null));

        assertThat(user.getRole()).isEqualTo("user");
        assertThat(user.getStatus()).isZero();
        assertThat(user.getNickname()).isEqualTo("alice@example.com");
        assertThat(encoder.matches("12345678", user.getPasswordHash())).isTrue();
        verify(userMapper).insert(any(User.class));
    }

    @Test
    void duplicateInsertIsMappedToConflict() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.insert(any(User.class))).thenThrow(new DuplicateKeyException("uk_account"));

        assertThatThrownBy(() -> authService.register(new RegisterRequest("alice@example.com", "123456", "12345678", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("账号已存在");
    }

    @Test
    void wrongPasswordIsRejected() {
        User user = new User();
        user.setAccount("alice");
        user.setPasswordHash(encoder.encode("12345678"));
        user.setStatus(0);
        when(userMapper.selectOne(any())).thenReturn(user);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "wrong-pass")))
                .isInstanceOf(BusinessException.class)
                .hasMessage("账号或密码错误");
    }

    @Test
    void disabledAccountCannotLogin() {
        User user = new User();
        user.setAccount("alice");
        user.setPasswordHash(encoder.encode("12345678"));
        user.setStatus(1);
        when(userMapper.selectOne(any())).thenReturn(user);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "12345678")))
                .isInstanceOf(BusinessException.class)
                .hasMessage("账号已被禁用");
    }
}
