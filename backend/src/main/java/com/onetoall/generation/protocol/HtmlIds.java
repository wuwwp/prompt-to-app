package com.onetoall.generation.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从开始标签里取 id；脚本里出现的 getElementById / 选择器不算。
 */
public final class HtmlIds {

    private static final Pattern ID =
            Pattern.compile("(?<![A-Za-z0-9_-])id\\s*=\\s*[\"']([^\"']+)[\"']");

    private HtmlIds() {
    }

    public static List<String> ids(String html) {
        List<String> result = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return result;
        }
        for (HtmlScanner.Tag tag : HtmlScanner.tags(html)) {
            if (tag.closing()) {
                continue;
            }
            Matcher matcher = ID.matcher(tag.text(html));
            while (matcher.find()) {
                result.add(matcher.group(1));
            }
        }
        return result;
    }
}
