package com.onetoall.auth.controller;

import com.onetoall.auth.dto.LoginRequest;
import com.onetoall.auth.dto.RegisterRequest;
import com.onetoall.auth.dto.UserVO;
import com.onetoall.auth.security.JwtService;
import com.onetoall.auth.service.AuthService;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.config.AppProperties;
import com.onetoall.user.entity.User;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;
    private final AppProperties properties;

    @PostMapping("/register")
    public ApiResponse<UserVO> register(@Valid @RequestBody RegisterRequest request,
                                        HttpServletResponse response) {
        User user = authService.register(request);
        writeToken(response, jwtService.issue(AuthService.principal(user)));
        return ApiResponse.ok(UserVO.from(user));
    }

    @PostMapping("/login")
    public ApiResponse<UserVO> login(@Valid @RequestBody LoginRequest request,
                                     HttpServletResponse response) {
        User user = authService.login(request);
        writeToken(response, jwtService.issue(AuthService.principal(user)));
        return ApiResponse.ok(UserVO.from(user));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        String token = readToken(request);
        if (token != null) {
            jwtService.revoke(token);
        }
        ResponseCookie cookie = ResponseCookie.from(properties.jwt().cookieName(), "")
                .httpOnly(true)
                .secure(properties.jwt().cookieSecure())
                .sameSite("Strict")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<UserVO> me() {
        User user = authService.requireUser(SecurityUtils.current().id());
        return ApiResponse.ok(UserVO.from(user));
    }

    private void writeToken(HttpServletResponse response, String token) {
        ResponseCookie cookie = ResponseCookie.from(properties.jwt().cookieName(), token)
                .httpOnly(true)
                .secure(properties.jwt().cookieSecure())
                .sameSite("Strict")
                .path("/")
                .maxAge(Duration.ofSeconds(jwtService.ttlSeconds()))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String readToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (properties.jwt().cookieName().equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
