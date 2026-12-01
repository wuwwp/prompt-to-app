package com.onetoall.generation.protocol;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 重复的 data-oid 是机械错误：模型偶尔把同一个值写在两个元素上。
 * 只改开始标签里的属性值，保留第一次出现的值，后面的依次加 "-2"、"-3"；
 * script / style 正文与注释一律不动，避免把脚本里的选择器也改了名。
 */
public final class OidDeduplicator {

    private static final Pattern OID = Pattern.compile("data-oid\\s*=\\s*([\"'])([^\"']*)\\1");

    private OidDeduplicator() {
    }

    public static String dedupe(String html) {
        if (html == null || html.isEmpty()) {
            return html;
        }
        List<HtmlScanner.Tag> tags = HtmlScanner.tags(html);
        Set<String> used = new HashSet<>();
        StringBuilder result = new StringBuilder(html.length() + 32);
        int last = 0;
        for (HtmlScanner.Tag tag : tags) {
            result.append(html, last, tag.start());
            String text = tag.text(html);
            result.append(tag.closing() ? text : rename(text, used));
            last = tag.end();
        }
        result.append(html, last, html.length());
        return result.toString();
    }

    private static String rename(String tag, Set<String> used) {
        Matcher matcher = OID.matcher(tag);
        StringBuilder output = new StringBuilder(tag.length());
        int last = 0;
        while (matcher.find()) {
            String value = matcher.group(2);
            String unique = value;
            if (!used.add(unique)) {
                int suffix = 2;
                while (!used.add(unique = value + "-" + suffix)) {
                    suffix++;
                }
            }
            output.append(tag, last, matcher.start(2)).append(unique);
            last = matcher.end(2);
        }
        if (last == 0) {
            return tag;
        }
        return output.append(tag, last, tag.length()).toString();
    }
}
