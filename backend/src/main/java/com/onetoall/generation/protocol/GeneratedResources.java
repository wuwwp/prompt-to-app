package com.onetoall.generation.protocol;

import java.util.Set;

/**
 * 生成产物允许引用的外部资源：检查器、注入器和预览 CSP 共用同一份清单，避免三处漂移。
 */
public final class GeneratedResources {

    public static final String TAILWIND_CDN = "https://cdn.tailwindcss.com";

    public static final Set<String> ALLOWED_HOSTS = Set.of(
            "cdn.tailwindcss.com", "cdn.jsdelivr.net", "unpkg.com",
            "fonts.googleapis.com", "fonts.gstatic.com");

    public static final String CSP = "default-src 'self'; "
            + "img-src 'self' data: https://cdn.jsdelivr.net https://unpkg.com; "
            + "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://unpkg.com https://fonts.googleapis.com; "
            + "script-src 'self' 'unsafe-inline' https://cdn.tailwindcss.com https://cdn.jsdelivr.net https://unpkg.com; "
            + "font-src 'self' data: https://fonts.gstatic.com; "
            + "connect-src 'self'";

    private GeneratedResources() {
    }
}
