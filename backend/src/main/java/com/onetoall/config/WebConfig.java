package com.onetoall.config;

import com.onetoall.ratelimit.RateLimitInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor rateLimitInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 只对标注了 @RateLimit 的方法生效；SSE、预览与静态资源不受影响
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
    }
}
