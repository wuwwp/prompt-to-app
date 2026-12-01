package com.onetoall.generation.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从开始标签里取 data-oid 与 id。脚本里出现的 "[data-oid=...]"、getElementById 不算。
 */
public final class HtmlOids {

    private static final Pattern OID = Pattern.compile("data-oid\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern ID = Pattern.compile("(?<![A-Za-z0-9_-])id\\s*=\\s*[\"']([^\"']+)[\"']");

    private HtmlOids() {
    }

    public static List<String> values(String html) {
        return attributes(html, OID);
    }

    public static List<String> ids(String html) {
        return attributes(html, ID);
    }

    private static List<String> attributes(String html, Pattern pattern) {
        List<String> result = new ArrayList<>();
        for (HtmlScanner.Tag tag : HtmlScanner.tags(html)) {
            if (tag.closing()) {
                continue;
            }
            Matcher matcher = pattern.matcher(tag.text(html));
            while (matcher.find()) {
                result.add(matcher.group(1));
            }
        }
        return result;
    }
}
