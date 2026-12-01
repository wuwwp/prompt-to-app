package com.onetoall.generation.edit;

import com.onetoall.generation.protocol.FilePaths;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 找出与选中元素相关的样式规则：选择器里出现了元素的 class、id 或标签名。
 * 只取最内层规则（花括号里不再有花括号），嵌套在 @media 里的规则也能被选中。
 */
public final class StyleRules {

    private static final int MAX_SELECTOR_CHARS = 300;

    private StyleRules() {
    }

    public static List<CssRule> forElement(Map<String, String> files, ElementRange element, int limit) {
        List<Pattern> patterns = patternsFor(element);
        List<CssRule> matched = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (!FilePaths.isCss(entry.getKey())) {
                continue;
            }
            for (CssRule rule : parse(entry.getKey(), entry.getValue())) {
                if (matched.size() >= limit) {
                    return matched;
                }
                if (matches(rule.selector(), patterns)) {
                    matched.add(new CssRule("css-" + (matched.size() + 1), rule.file(),
                            rule.selector(), rule.start(), rule.end()));
                }
            }
        }
        return matched;
    }

    static List<CssRule> parse(String path, String css) {
        List<CssRule> rules = new ArrayList<>();
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < css.length(); i++) {
            char c = css.charAt(i);
            if (c == '{') {
                open.add(i);
            } else if (c == '}' && !open.isEmpty()) {
                int start = open.remove(open.size() - 1);
                String body = css.substring(start + 1, i);
                if (body.indexOf('{') >= 0) {
                    continue;
                }
                int selectorStart = selectorStart(css, start);
                String selector = css.substring(selectorStart, start).trim();
                if (selector.isEmpty() || selector.length() > MAX_SELECTOR_CHARS) {
                    continue;
                }
                rules.add(new CssRule("", path, selector, selectorStart, i + 1));
            }
        }
        return rules;
    }

    /** 每个元素只需编译一次，避免在规则循环里反复 Pattern.compile。 */
    private static List<Pattern> patternsFor(ElementRange element) {
        List<Pattern> patterns = new ArrayList<>();
        for (String className : element.classes()) {
            patterns.add(Pattern.compile("\\." + Pattern.quote(className) + "(?![A-Za-z0-9_-])"));
        }
        if (!element.id().isEmpty()) {
            patterns.add(Pattern.compile("#" + Pattern.quote(element.id()) + "(?![A-Za-z0-9_-])"));
        }
        patterns.add(Pattern.compile("(?<![A-Za-z0-9_-])" + Pattern.quote(element.tag())
                + "(?![A-Za-z0-9_-])"));
        return patterns;
    }

    private static boolean matches(String selector, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(selector).find()) {
                return true;
            }
        }
        return false;
    }

    private static int selectorStart(String css, int openBrace) {
        int i = openBrace - 1;
        while (i >= 0) {
            char c = css.charAt(i);
            if (c == '}' || c == '{' || c == ';') {
                i++;
                break;
            }
            i--;
        }
        int start = Math.max(i, 0);
        while (start < css.length() && Character.isWhitespace(css.charAt(start))) {
            start++;
        }
        return start;
    }
}
