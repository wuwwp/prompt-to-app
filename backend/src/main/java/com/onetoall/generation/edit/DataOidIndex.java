package com.onetoall.generation.edit;

import com.onetoall.generation.protocol.FilePaths;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 HTML 源码建立 data-oid 到源码区间的索引。
 * 只做标签层扫描：跳过注释与 script/style 正文，按同名标签配对找到元素结尾。
 */
public final class DataOidIndex {

    private static final Pattern OID = Pattern.compile("data-oid\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern ID = Pattern.compile("\\bid\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Set<String> VOID_TAGS = Set.of(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr");
    private static final Set<String> RAW_TEXT_TAGS = Set.of("script", "style");

    private DataOidIndex() {
    }

    public static List<ElementRange> parse(String path, String html) {
        List<ElementRange> elements = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return elements;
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
            if (lt + 1 >= html.length() || !Character.isLetter(html.charAt(lt + 1))) {
                i = lt + 1;
                continue;
            }
            int gt = tagEnd(html, lt);
            if (gt < 0) {
                break;
            }
            String openTag = html.substring(lt, gt + 1);
            String tag = tagName(openTag);
            if (RAW_TEXT_TAGS.contains(tag)) {
                i = skipRawText(html, tag, gt + 1);
                continue;
            }
            Matcher oid = OID.matcher(openTag);
            if (!oid.find() || oid.group(1).isBlank()) {
                i = gt + 1;
                continue;
            }
            int end = elementEnd(html, tag, gt + 1, openTag);
            if (end < 0) {
                i = gt + 1;
                continue;
            }
            elements.add(new ElementRange(oid.group(1), path, tag, lt, end,
                    attribute(ID, openTag), classes(openTag)));
            // 继续扫描元素内部：嵌套元素同样需要进索引
            i = gt + 1;
        }
        return elements;
    }

    public static List<ElementRange> parseAll(Map<String, String> files) {
        List<ElementRange> elements = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (FilePaths.isHtml(entry.getKey())) {
                elements.addAll(parse(entry.getKey(), entry.getValue()));
            }
        }
        return elements;
    }

    public static ElementRange find(Map<String, String> files, String oid) {
        for (ElementRange element : parseAll(files)) {
            if (element.oid().equals(oid)) {
                return element;
            }
        }
        return null;
    }

    private static int elementEnd(String html, String tag, int from, String openTag) {
        if (openTag.endsWith("/>") || VOID_TAGS.contains(tag)) {
            return from;
        }
        int depth = 1;
        int i = from;
        while (i < html.length()) {
            int lt = html.indexOf('<', i);
            if (lt < 0) {
                return -1;
            }
            if (html.startsWith("<!--", lt)) {
                int close = html.indexOf("-->", lt + 4);
                i = close < 0 ? html.length() : close + 3;
                continue;
            }
            int gt = tagEnd(html, lt);
            if (gt < 0) {
                return -1;
            }
            String candidate = html.substring(lt, gt + 1);
            if (candidate.startsWith("</")) {
                if (tagName(candidate).equals(tag)) {
                    depth--;
                    if (depth == 0) {
                        return gt + 1;
                    }
                }
            } else {
                String name = tagName(candidate);
                if (RAW_TEXT_TAGS.contains(name)) {
                    i = skipRawText(html, name, gt + 1);
                    continue;
                }
                if (name.equals(tag) && !candidate.endsWith("/>")) {
                    depth++;
                }
            }
            i = gt + 1;
        }
        return -1;
    }

    private static int skipRawText(String html, String tag, int from) {
        String close = "</" + tag;
        int index = indexOfIgnoreCase(html, close, from);
        if (index < 0) {
            return html.length();
        }
        int gt = tagEnd(html, index);
        return gt < 0 ? html.length() : gt + 1;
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
        return raw.substring(start, i).toLowerCase(java.util.Locale.ROOT);
    }

    private static String attribute(Pattern pattern, String tag) {
        Matcher matcher = pattern.matcher(tag);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static List<String> classes(String tag) {
        String value = attribute(CLASS, tag);
        if (value.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : value.trim().split("\\s+")) {
            if (!part.isBlank()) {
                result.add(part);
            }
        }
        return result;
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
