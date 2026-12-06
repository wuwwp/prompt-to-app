package com.onetoall.generation.protocol;

import java.util.Locale;
import java.util.Set;

/**
 * 生成产物路径的唯一校验点：只允许应用目录内的 html / css / js 相对路径。
 */
public final class FilePaths {

    public static final int MAX_LENGTH = 160;
    public static final int MAX_DEPTH = 5;

    /** 静态产物只允许这三类；Vue 工程在此基础上增加源码类型。 */
    public static final Set<String> STATIC_EXTENSIONS = Set.of("html", "css", "js");
    public static final Set<String> VUE_EXTENSIONS =
            Set.of("html", "css", "js", "vue", "ts", "json", "svg");

    private static final Set<String> EXTENSIONS = VUE_EXTENSIONS;
    private static final java.util.regex.Pattern PATH =
            java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]*");

    private FilePaths() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("路径为空");
        }
        String path = raw.trim().replace('\\', '/');
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        if (path.isEmpty()) {
            throw new IllegalArgumentException("路径为空");
        }
        if (path.startsWith("/")) {
            throw new IllegalArgumentException("不允许绝对路径：" + raw);
        }
        if (path.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("路径过长：" + raw);
        }
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("路径包含非法字符：" + raw);
        }
        String[] segments = path.split("/", -1);
        if (segments.length > MAX_DEPTH) {
            throw new IllegalArgumentException("目录层级过深：" + raw);
        }
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("路径不允许穿越：" + raw);
            }
        }
        String extension = extension(path);
        if (!EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的文件类型：" + raw);
        }
        return path;
    }

    /**
     * 目录只用于列文件/搜索，不要求扩展名；返回带尾斜杠的前缀，根目录返回空串。
     */
    public static String normalizeDir(String raw) {
        if (raw == null) {
            return "";
        }
        String dir = raw.trim().replace('\\', '/');
        while (dir.startsWith("./")) {
            dir = dir.substring(2);
        }
        if (dir.isEmpty() || ".".equals(dir)) {
            return "";
        }
        if (dir.startsWith("/")) {
            throw new IllegalArgumentException("目录必须位于应用内：" + raw);
        }
        while (dir.endsWith("/")) {
            dir = dir.substring(0, dir.length() - 1);
        }
        if (dir.isEmpty()) {
            return "";
        }
        if (dir.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("目录过长：" + raw);
        }
        if (!PATH.matcher(dir).matches()) {
            throw new IllegalArgumentException("目录包含非法字符：" + raw);
        }
        String[] segments = dir.split("/", -1);
        if (segments.length > MAX_DEPTH) {
            throw new IllegalArgumentException("目录层级过深：" + raw);
        }
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("目录不允许穿越：" + raw);
            }
        }
        return dir.endsWith("/") ? dir : dir + "/";
    }

    public static String extension(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isHtml(String path) {
        return "html".equals(extension(path));
    }

    public static boolean isCss(String path) {
        return "css".equals(extension(path));
    }

    public static boolean isJs(String path) {
        return "js".equals(extension(path));
    }
}
