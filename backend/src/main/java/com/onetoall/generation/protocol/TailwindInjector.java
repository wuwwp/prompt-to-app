package com.onetoall.generation.protocol;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型经常直接写 Tailwind 工具类。若页面用了工具类却没有引入脚本，这里补一行，
 * 避免产物在浏览器里完全失去样式；检测不到工具类时不做任何改动。
 */
@Component
public class TailwindInjector {

    private static final String SCRIPT_TAG =
            "<script src=\"" + GeneratedResources.TAILWIND_CDN + "\"></script>";
    private static final Pattern CLASS_ATTR = Pattern.compile("class\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Set<String> PREFIXES = Set.of(
            "p-", "px-", "py-", "pt-", "pb-", "pl-", "pr-",
            "m-", "mx-", "my-", "mt-", "mb-", "ml-", "mr-",
            "w-", "h-", "max-w-", "min-h-", "gap-", "space-",
            "items-", "justify-", "text-", "bg-", "border", "rounded",
            "shadow", "font-", "leading-", "tracking-", "transition",
            "overflow-", "z-", "hover:", "focus:", "sm:", "md:", "lg:", "xl:");
    private static final Set<String> EXACT = Set.of(
            "flex", "grid", "hidden", "block", "inline-block", "inline-flex",
            "relative", "absolute", "fixed", "sticky", "container", "truncate",
            "uppercase", "lowercase", "capitalize");

    public String inject(String html) {
        if (html == null || !html.contains("<html")) {
            return html;
        }
        if (html.contains(GeneratedResources.TAILWIND_CDN)) {
            return html;
        }
        if (!usesUtilityClasses(html)) {
            return html;
        }
        int headEnd = html.toLowerCase(java.util.Locale.ROOT).indexOf("</head>");
        if (headEnd < 0) {
            return html;
        }
        return html.substring(0, headEnd) + "  " + SCRIPT_TAG + "\n" + html.substring(headEnd);
    }

    static boolean usesUtilityClasses(String html) {
        Matcher matcher = CLASS_ATTR.matcher(html);
        while (matcher.find()) {
            for (String token : WHITESPACE.split(matcher.group(1))) {
                String value = token.trim();
                if (value.isEmpty()) {
                    continue;
                }
                if (EXACT.contains(value)) {
                    return true;
                }
                for (String prefix : PREFIXES) {
                    if (value.startsWith(prefix)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
