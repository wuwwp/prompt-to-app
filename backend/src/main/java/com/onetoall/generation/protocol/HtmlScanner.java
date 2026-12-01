package com.onetoall.generation.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 只把 HTML 里的标签切出来，跳过注释与 script/style 正文。
 * 解析 data-oid、检查 id 引用时都从这里取，避免把脚本里的字符串当成真实标记。
 */
public final class HtmlScanner {

    private static final Set<String> RAW_TEXT_TAGS = Set.of("script", "style");

    public record Tag(int start, int end, String name, boolean closing) {
        public String text(String html) {
            return html.substring(start, end);
        }
    }

    private HtmlScanner() {
    }

    public static List<Tag> tags(String html) {
        List<Tag> tags = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return tags;
        }
        int i = 0;
        while (i < html.length()) {
            int lt = html.indexOf('<', i);
            if (lt < 0) {
                break;
            }
            if (html.startsWith("<!--", lt)) {
                int close = html.indexOf("-->", lt + 4);
                i = close < 0 ? html.length() : close + 3;
                continue;
            }
            if (lt + 1 >= html.length() || !isTagStart(html.charAt(lt + 1))) {
                i = lt + 1;
                continue;
            }
            int gt = tagEnd(html, lt);
            if (gt < 0) {
                break;
            }
            String raw = html.substring(lt, gt + 1);
            boolean closing = raw.startsWith("</");
            String name = tagName(raw);
            tags.add(new Tag(lt, gt + 1, name, closing));
            i = gt + 1;
            if (!closing && RAW_TEXT_TAGS.contains(name)) {
                int close = indexOfIgnoreCase(html, "</" + name, i);
                if (close < 0) {
                    break;
                }
                int closeGt = tagEnd(html, close);
                if (closeGt < 0) {
                    break;
                }
                tags.add(new Tag(close, closeGt + 1, name, true));
                i = closeGt + 1;
            }
        }
        return tags;
    }

    private static boolean isTagStart(char c) {
        return Character.isLetter(c) || c == '!' || c == '/';
    }

    /** 返回标签右尖括号的下标，忽略引号里的内容。 */
    private static int tagEnd(String html, int lt) {
        char quote = 0;
        for (int i = lt + 1; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static String tagName(String raw) {
        int i = 1;
        if (raw.startsWith("</")) {
            i = 2;
        }
        int start = i;
        while (i < raw.length() && (Character.isLetterOrDigit(raw.charAt(i)) || raw.charAt(i) == '-')) {
            i++;
        }
        return raw.substring(start, i).toLowerCase(Locale.ROOT);
    }

    private static int indexOfIgnoreCase(String text, String needle, int from) {
        for (int i = from; i <= text.length() - needle.length(); i++) {
            if (text.regionMatches(true, i, needle, 0, needle.length())) {
                return i;
            }
        }
        return -1;
    }
}
