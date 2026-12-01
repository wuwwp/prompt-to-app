package com.onetoall.generation.edit;

import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.protocol.HtmlOids;
import com.onetoall.generation.protocol.HtmlScanner;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 HTML 源码建立 data-oid 到源码区间的索引。
 * 标签切分复用 HtmlScanner（跳过注释与 script/style 正文），这里只负责按嵌套配对闭合。
 */
public final class DataOidIndex {

    private static final Pattern ID = Pattern.compile("\\bid\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Set<String> VOID_TAGS = Set.of(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr");

    private DataOidIndex() {
    }

    public static List<ElementRange> parse(String path, String html) {
        List<ElementRange> elements = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return elements;
        }
        List<Open> stack = new ArrayList<>();
        for (HtmlScanner.Tag tag : HtmlScanner.tags(html)) {
            String text = tag.text(html);
            if (tag.closing()) {
                close(stack, tag.name(), tag.end(), path, elements);
                continue;
            }
            Matcher oid = HtmlOids.OID_PATTERN.matcher(text);
            String oidValue = oid.find() && !oid.group(1).isBlank() ? oid.group(1) : null;
            if (text.endsWith("/>") || VOID_TAGS.contains(tag.name())) {
                if (oidValue != null) {
                    elements.add(new ElementRange(oidValue, path, tag.name(), tag.start(), tag.end(),
                            attribute(ID, text), classes(text)));
                }
            } else {
                stack.add(new Open(tag.name(), tag.start(), oidValue,
                        attribute(ID, text), classes(text)));
            }
        }
        elements.sort(Comparator.comparingInt(ElementRange::start));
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

    private static void close(List<Open> stack, String name, int end, String path,
                              List<ElementRange> out) {
        for (int i = stack.size() - 1; i >= 0; i--) {
            Open open = stack.get(i);
            if (!open.name.equals(name)) {
                continue;
            }
            // 未闭合的内层标签随外层一起丢弃，与浏览器修正后的结构无冲突
            stack.subList(i, stack.size()).clear();
            if (open.oid != null) {
                out.add(new ElementRange(open.oid, path, name, open.start, end,
                        open.id, open.classes));
            }
            return;
        }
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

    private record Open(String name, int start, String oid, String id, List<String> classes) {
    }
}
