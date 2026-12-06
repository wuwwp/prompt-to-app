package com.onetoall.generation.check;

import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.protocol.GeneratedResources;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 生成产物的静态检查只保留确定性、与“能不能交付”直接相关的部分：
 * 外链白名单、本地引用是否存在、路径是否越界、入口、空内容、大小。
 * 语法与运行问题交给浏览器；页面能不能跑以运行检查为准。
 */
@Component
public class StaticChecker {

    public static final int MAX_FILE_BYTES = 512 * 1024;
    public static final int MAX_TOTAL_BYTES = 2 * 1024 * 1024;
    public static final int MAX_FILES = 12;

    private static final Pattern EXTERNAL = Pattern.compile(
            "(?:src|href)\\s*=\\s*[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOCAL_REF = Pattern.compile(
            "(?:src|href)\\s*=\\s*[\"']([^\"'#?]+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_URL = Pattern.compile(
            "url\\(\\s*[\"']?([^\"')]+)[\"']?\\s*\\)", Pattern.CASE_INSENSITIVE);

    /**
     * 全部文件逐个检查，用于测试或独立校验。
     */
    public List<String> checkAll(Map<String, String> files) {
        List<String> errors = new ArrayList<>(checkProduct(files));
        if (files != null) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                errors.addAll(checkFile(entry.getKey(), entry.getValue()));
            }
        }
        return errors;
    }

    /**
     * 只做跨文件检查：入口、数量、总大小、引用是否都落在产物里。
     */
    public List<String> checkProduct(Map<String, String> files) {
        List<String> errors = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            errors.add("没有生成任何文件");
            return errors;
        }
        if (!files.containsKey("index.html") && files.keySet().stream()
                .noneMatch(path -> path.endsWith("/index.html"))) {
            errors.add("缺少入口文件 index.html");
        }
        if (files.size() > MAX_FILES) {
            errors.add("文件数量超过 " + MAX_FILES + " 个");
        }
        int total = 0;
        for (Map.Entry<String, String> entry : files.entrySet()) {
            total += entry.getValue() == null ? 0
                    : entry.getValue().getBytes(StandardCharsets.UTF_8).length;
            errors.addAll(checkReferences(entry.getKey(), entry.getValue(), files.keySet()));
        }
        if (total > MAX_TOTAL_BYTES) {
            errors.add("产物总大小超过 " + MAX_TOTAL_BYTES / 1024 + "KB");
        }
        return errors;
    }

    /**
     * 生成单个文件时先校验它引用的本地文件是否都在清单里，避免写完才发现引用落空。
     */
    public List<String> checkReferences(String path, String content, Set<String> available) {
        List<String> errors = new ArrayList<>();
        if (!isReferenceHolder(path) || content == null) {
            return errors;
        }
        Matcher matcher = LOCAL_REF.matcher(content);
        while (matcher.find()) {
            String ref = matcher.group(1).trim();
            if (isExternalReference(ref)) {
                continue;
            }
            if (ref.startsWith("/")) {
                errors.add(path + " 使用了绝对路径：" + ref);
            } else if (ref.contains("..")) {
                errors.add(path + " 使用了越界路径：" + ref);
            } else if (!available.contains(ref) && !available.contains(stripPrefix(path, ref))) {
                errors.add(path + " 引用了清单之外的文件：" + ref);
            }
        }
        errors.addAll(checkCssUrls(path, content));
        return errors;
    }

    private static boolean isReferenceHolder(String path) {
        String extension = FilePaths.extension(path);
        return "html".equals(extension) || "css".equals(extension)
                || "vue".equals(extension) || "js".equals(extension) || "ts".equals(extension);
    }

    private static String stripPrefix(String path, String ref) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? ref : path.substring(0, slash + 1) + ref;
    }

    private static boolean isExternalReference(String ref) {
        return ref.startsWith("//") || ref.startsWith("data:")
                || ref.startsWith("mailto:") || ref.startsWith("javascript:")
                || ref.startsWith("http://") || ref.startsWith("https://");
    }

    public List<String> checkFile(String path, String content) {
        List<String> errors = new ArrayList<>();
        if (content == null || content.isBlank()) {
            errors.add(path + " 内容为空");
            return errors;
        }
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_FILE_BYTES) {
            errors.add(path + " 超过 " + MAX_FILE_BYTES / 1024 + "KB");
        }
        String extension = FilePaths.extension(path);
        if (!FilePaths.VUE_EXTENSIONS.contains(extension)) {
            errors.add(path + " 不是支持的文件类型");
        } else {
            checkExternalLinks(path, content, errors);
        }
        return errors;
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
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !GeneratedResources.ALLOWED_HOSTS.contains(host)) {
                if (reported.add(url)) {
                    errors.add(path + " 引用了未授权的外部资源：" + url);
                }
            }
        }
    }

    /**
     * 图片只允许内联：CSS url(...) 不能指向外部地址。
     */
    private List<String> checkCssUrls(String path, String content) {
        String extension = FilePaths.extension(path);
        if (!"css".equals(extension) && !"html".equals(extension)
                && !"vue".equals(extension)) {
            return List.of();
        }
        List<String> errors = new ArrayList<>();
        Matcher matcher = CSS_URL.matcher(content);
        Set<String> reported = new LinkedHashSet<>();
        while (matcher.find()) {
            String ref = matcher.group(1).trim();
            if (ref.isEmpty() || ref.startsWith("data:") || ref.startsWith("#")
                    || ref.startsWith("about:")) {
                continue;
            }
            if ((ref.startsWith("http://") || ref.startsWith("https://")
                    || ref.startsWith("//")) && reported.add(ref)) {
                errors.add(path + " 的样式引用了外部图片或资源：" + ref);
            }
        }
        return errors;
    }
}
