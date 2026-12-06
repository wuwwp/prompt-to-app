package com.onetoall.common.security;

import com.onetoall.common.exception.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static UserPrincipal current() {
        UserPrincipal principal = currentOrNull();
        if (principal == null) {
            throw BusinessException.unauthorized();
        }
        return principal;
    }

    /** 限流等场景需要“有就取、没有按匿名处理”，不抛异常。 */
    public static UserPrincipal currentOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserPrincipal principal
                ? principal : null;
    }
}
