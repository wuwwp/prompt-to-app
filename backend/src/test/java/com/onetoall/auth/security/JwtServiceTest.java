package com.onetoall.auth.security;

import com.onetoall.common.security.UserPrincipal;
import com.onetoall.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtServiceTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(ops);
        AppProperties properties = new AppProperties(
                new AppProperties.Jwt("0123456789abcdef0123456789abcdef", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Edit(12, 120),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"));
        jwtService = new JwtService(properties, redis);
    }

    @Test
    void issueAndParseRoundTrip() {
        UserPrincipal principal = new UserPrincipal(7L, "alice", "user");

        String token = jwtService.issue(principal);
        UserPrincipal parsed = jwtService.parse(token);

        assertThat(parsed).isEqualTo(principal);
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtService.issue(new UserPrincipal(7L, "alice", "user"));

        assertThatThrownBy(() -> jwtService.parse(token + "x"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void revokeAddsTokenToBlacklist() {
        String token = jwtService.issue(new UserPrincipal(7L, "alice", "user"));

        jwtService.revoke(token);

        verify(ops).set(startsWith("jwt:blacklist:"), eq("1"), any(Duration.class));
    }

    @Test
    void shortSecretFailsFast() {
        AppProperties bad = new AppProperties(
                new AppProperties.Jwt("short", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Edit(12, 120),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"));

        assertThatThrownBy(() -> new JwtService(bad, redis))
                .isInstanceOf(IllegalStateException.class);
    }
}
