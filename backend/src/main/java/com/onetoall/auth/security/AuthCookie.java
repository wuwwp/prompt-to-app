package com.onetoall.auth.security;

import com.onetoall.config.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 认证 Cookie 的唯一构造点：登录写入、登出清除共用同一组属性。
 */
@Component
@RequiredArgsConstructor
public class AuthCookie {

    private final AppProperties properties;

    public void write(HttpServletResponse response, String token) {
        add(response, token, Duration.ofSeconds(properties.jwt().ttlSeconds()));
    }

    public void clear(HttpServletResponse response) {
        add(response, "", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(properties.jwt().cookieName(), value)
                .httpOnly(true)
                .secure(properties.jwt().cookieSecure())
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
