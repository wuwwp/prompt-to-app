package com.onetoall.auth.controller;

import com.onetoall.auth.dto.LoginRequest;
import com.onetoall.auth.dto.RegisterRequest;
import com.onetoall.auth.dto.UserVO;
import com.onetoall.auth.security.AuthCookie;
import com.onetoall.auth.security.JwtService;
import com.onetoall.auth.security.TokenResolver;
import com.onetoall.auth.service.AuthService;
import com.onetoall.auth.service.EmailVerificationService;
import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.ratelimit.RateLimit;
import com.onetoall.user.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;
    private final AuthCookie authCookie;
    private final TokenResolver tokenResolver;
    private final EmailVerificationService emailVerification;

    @RateLimit("auth")
    @PostMapping("/verification-code")
    public ApiResponse<Void> verificationCode(@jakarta.validation.Valid @RequestBody com.onetoall.auth.dto.VerificationCodeRequest request) {
        emailVerification.send(request.email());
        return ApiResponse.ok();
    }

    @RateLimit("auth")
    @PostMapping("/register")
    public ApiResponse<UserVO> register(@Valid @RequestBody RegisterRequest request,
                                        HttpServletResponse response) {
        User user = authService.register(request);
        authCookie.write(response, jwtService.issue(AuthService.principal(user)));
        return ApiResponse.ok(UserVO.from(user));
    }

    @RateLimit("auth")
    @PostMapping("/login")
    public ApiResponse<UserVO> login(@Valid @RequestBody LoginRequest request,
                                     HttpServletResponse response) {
        User user = authService.login(request);
        authCookie.write(response, jwtService.issue(AuthService.principal(user)));
        return ApiResponse.ok(UserVO.from(user));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        String token = tokenResolver.resolve(request);
        if (token != null) {
            jwtService.revoke(token);
        }
        authCookie.clear(response);
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<UserVO> me() {
        User user = authService.requireUser(SecurityUtils.current().id());
        return ApiResponse.ok(UserVO.from(user));
    }
}
