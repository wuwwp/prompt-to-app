package com.onetoall.generation.protocol;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 生成产物允许引用的外部资源：检查器白名单与预览 CSP 都从这里生成，避免两处漂移。
 */
public final class GeneratedResources {

    public static final String TAILWIND_HOST = "cdn.tailwindcss.com";
    public static final String TAILWIND_CDN = "https://" + TAILWIND_HOST;

    public static final Set<String> SCRIPT_HOSTS = Set.of(
            TAILWIND_HOST, "cdn.jsdelivr.net", "unpkg.com");
    public static final Set<String> STYLE_HOSTS = Set.of(
            "cdn.jsdelivr.net", "unpkg.com", "fonts.googleapis.com");
    public static final Set<String> IMAGE_HOSTS = Set.of(
            "cdn.jsdelivr.net", "unpkg.com");
    public static final Set<String> FONT_HOSTS = Set.of("fonts.gstatic.com");

    public static final Set<String> ALLOWED_HOSTS = Stream.of(
                    SCRIPT_HOSTS, STYLE_HOSTS, IMAGE_HOSTS, FONT_HOSTS)
            .flatMap(Set::stream)
            .collect(Collectors.toUnmodifiableSet());

    public static final String CSP = "default-src 'self'; "
            + "img-src 'self' data: " + sources(IMAGE_HOSTS) + "; "
            + "style-src 'self' 'unsafe-inline' " + sources(STYLE_HOSTS) + "; "
            + "script-src 'self' 'unsafe-inline' " + sources(SCRIPT_HOSTS) + "; "
            + "font-src 'self' data: " + sources(FONT_HOSTS) + "; "
            + "connect-src 'self'";

    private GeneratedResources() {
    }

    private static String sources(Set<String> hosts) {
        return hosts.stream().sorted()
                .map(host -> "https://" + host)
                .collect(Collectors.joining(" "));
    }
}
