package com.onetoall.generation.check;

import com.onetoall.generation.protocol.FilePaths;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 生成产物的静态检查：语法形态、data-oid、外链白名单、本地引用是否存在。
 * 只做确定性检查，不对模型输出写内容断言。
 */
@Component
public class StaticChecker {

    public static final int MAX_FILE_BYTES = 512 * 1024;
    public static final int MAX_TOTAL_BYTES = 2 * 1024 * 1024;

    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "cdn.tailwindcss.com", "cdn.jsdelivr.net", "unpkg.com",
            "fonts.googleapis.com", "fonts.gstatic.com");

    private static final Pattern OID = Pattern.compile("data-oid\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Pattern EXTERNAL = Pattern.compile(
            "(?:src|href)\\s*=\\s*[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCAL_REF = Pattern.compile(
            "(?:src|href)\\s*=\\s*[\"']([^\"'#?]+)[\"']", Pattern.CASE_INSENSITIVE);

    public List<String> checkAll(Map<String, String> files) {
        List<String> errors = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            errors.add("没有生成任何文件");
            return errors;
        }
        if (!files.containsKey("index.html")) {
            errors.add("缺少入口文件 index.html");
        }
        int total = 0;
        for (Map.Entry<String, String> entry : files.entrySet()) {
            total += entry.getValue() == null ? 0 : entry.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            errors.addAll(checkFile(entry.getKey(), entry.getValue()));
        }
        if (total > MAX_TOTAL_BYTES) {
            errors.add("产物总大小超过 " + MAX_TOTAL_BYTES / 1024 + "KB");
        }
        errors.addAll(checkLocalRefs(files));
        return errors;
    }

    /**
     * 生成单个 HTML 时校验它引用的本地文件是否都在文件清单里，避免写完才发现引用落空。
     */
    public List<String> checkReferences(String path, String content, Set<String> available) {
        List<String> errors = new ArrayList<>();
        if (!FilePaths.isHtml(path) || content == null) {
            return errors;
        }
        Matcher matcher = LOCAL_REF.matcher(content);
        while (matcher.find()) {
            String ref = matcher.group(1).trim();
            if (ref.isEmpty() || ref.startsWith("//") || ref.startsWith("data:")
                    || ref.startsWith("mailto:") || ref.startsWith("javascript:")
                    || ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("#")) {
                continue;
            }
            if (ref.startsWith("/") || ref.contains("..")) {
                continue;
            }
            if (!available.contains(ref)) {
                errors.add(path + " 引用了清单之外的文件：" + ref);
            }
        }
        return errors;
    }

    public List<String> checkFile(String path, String content) {
        List<String> errors = new ArrayList<>();
        if (content == null || content.isBlank()) {
            errors.add(path + " 内容为空");
            return errors;
        }
        int bytes = content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (bytes > MAX_FILE_BYTES) {
            errors.add(path + " 超过 " + MAX_FILE_BYTES / 1024 + "KB");
        }
        if (FilePaths.isHtml(path)) {
            checkHtml(path, content, errors);
        } else if (FilePaths.isCss(path)) {
            if (!balanced(content, false)) {
                errors.add(path + " 花括号不配对");
            }
        } else if (FilePaths.isJs(path)) {
            if (!balanced(content, true)) {
                errors.add(path + " 括号不配对");
            }
        } else {
            errors.add(path + " 不是支持的文件类型");
        }
        checkExternalLinks(path, content, errors);
        if (content.contains("TODO") || content.contains("待补充") || content.contains("省略")) {
            errors.add(path + " 含有未完成的占位内容");
        }
        return errors;
    }

    private void checkHtml(String path, String content, List<String> errors) {
        String lower = content.toLowerCase(Locale.ROOT);
        if (!lower.contains("<!doctype html")) {
            errors.add(path + " 缺少 <!doctype html>");
        }
        if (!lower.contains("<html") || !lower.contains("</html>")) {
            errors.add(path + " 不是完整的 HTML 文档");
        }
        if (count(lower, "<script") != count(lower, "</script>")) {
            errors.add(path + " 的 script 标签未闭合");
        }
        if (count(lower, "<style") != count(lower, "</style>")) {
            errors.add(path + " 的 style 标签未闭合");
        }
        Matcher oid = OID.matcher(content);
        Set<String> seen = new HashSet<>();
        int count = 0;
        while (oid.find()) {
            String value = oid.group(1).trim();
            count++;
            if (value.isEmpty()) {
                errors.add(path + " 存在空的 data-oid");
            } else if (!seen.add(value)) {
                errors.add(path + " 存在重复的 data-oid：" + value);
            }
        }
        if (count < 3) {
            errors.add(path + " 至少需要 3 个 data-oid 标记，当前 " + count + " 个");
        }
    }

    private void checkExternalLinks(String path, String content, List<String> errors) {
        Matcher matcher = EXTERNAL.matcher(content);
        Set<String> reported = new LinkedHashSet<>();
        while (matcher.find()) {
            String url = matcher.group(1);
            URI uri;
            try {
                uri = URI.create(url);
            } catch (IllegalArgumentException ex) {
                errors.add(path + " 含有非法外链：" + url);
                continue;
            }
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !ALLOWED_HOSTS.contains(host)) {
                if (reported.add(url)) {
                    errors.add(path + " 引用了未授权的外部资源：" + url);
                }
            }
        }
    }

    private List<String> checkLocalRefs(Map<String, String> files) {
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (!FilePaths.isHtml(entry.getKey())) {
                continue;
            }
            Matcher matcher = LOCAL_REF.matcher(entry.getValue());
            while (matcher.find()) {
                String ref = matcher.group(1).trim();
                if (ref.isEmpty() || ref.startsWith("//") || ref.startsWith("data:")
                        || ref.startsWith("mailto:") || ref.startsWith("javascript:")
                        || ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("#")) {
                    continue;
                }
                if (ref.startsWith("/")) {
                    errors.add(entry.getKey() + " 使用了绝对路径：" + ref);
                    continue;
                }
                if (ref.contains("..")) {
                    errors.add(entry.getKey() + " 使用了越界路径：" + ref);
                    continue;
                }
                if (!files.containsKey(ref)) {
                    errors.add(entry.getKey() + " 引用了不存在的文件：" + ref);
                }
            }
        }
        return errors;
    }

    /**
     * 跳过字符串、模板字面量与注释后，检查括号是否配对。
     */
    static boolean balanced(String code, boolean js) {
        Map<Character, Integer> stack = new HashMap<>();
        char state = 0;
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            char next = i + 1 < code.length() ? code.charAt(i + 1) : 0;
            if (state == '\'') {
                if (c == '\\') i++;
                else if (c == '\'') state = 0;
                continue;
            }
            if (state == '"') {
                if (c == '\\') i++;
                else if (c == '"') state = 0;
                continue;
            }
            if (state == '`') {
                if (c == '\\') i++;
                else if (c == '`') state = 0;
                continue;
            }
            if (state == 'l') {
                if (c == '\n') state = 0;
                continue;
            }
            if (state == 'b') {
                if (c == '*' && next == '/') {
                    state = 0;
                    i++;
                }
                continue;
            }
            if (c == '\'') {
                state = '\'';
                continue;
            }
            if (c == '"') {
                state = '"';
                continue;
            }
            if (js && c == '`') {
                state = '`';
                continue;
            }
            if (c == '/' && next == '/') {
                state = 'l';
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                state = 'b';
                i++;
                continue;
            }
            if (c == '{' || c == '[' || c == '(') {
                stack.merge(c, 1, Integer::sum);
            } else if (c == '}' || c == ']' || c == ')') {
                char open = c == '}' ? '{' : c == ']' ? '[' : '(';
                Integer count = stack.get(open);
                if (count == null || count == 0) {
                    return false;
                }
                stack.put(open, count - 1);
            }
        }
        if (state == '\'' || state == '"' || state == '`' || state == 'b') {
            return false;
        }
        return stack.values().stream().allMatch(value -> value == 0);
    }

    private static int count(String text, String token) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }
}
