package com.onetoall.deploy.service;

import com.onetoall.app.entity.App;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.service.VersionService;
import com.onetoall.generation.vue.VueFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 下载的是纯净产物：只有生成的文件本身，不带编辑脚本、依赖与构建产物。
 * 路径合法性复用生成阶段的唯一定义；产物模型之外的路径直接丢弃。
 */
@Component
@RequiredArgsConstructor
public class VersionArchive {

    private static final Set<String> EXCLUDED_DIRS = Set.of(".git", "node_modules", "dist", "build");

    private final VersionService versionService;

    public Archive build(AppVersion version, App app) {
        byte[] content = zip(versionService.snapshot(version));
        return new Archive(safeName(app.getName()) + "-v" + version.getVersionNo() + ".zip", content);
    }

    public static byte[] zip(Map<String, String> files) {
        int sizeHint = files.values().stream().mapToInt(String::length).sum() + 512;
        // Vue 工程下载源码，不要把 dist 构建产物再打一份进去
        boolean vue = VueFiles.isVue(files);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, sizeHint));
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                if (excluded(entry.getKey())) {
                    continue;
                }
                if (vue && !entry.getKey().startsWith("source/")) {
                    continue;
                }
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        } catch (IOException ex) {
            throw new GenerationException("ARCHIVE_FAILED", "源码打包失败");
        }
    }

    static boolean excluded(String path) {
        String normalized;
        try {
            normalized = FilePaths.normalize(path);
        } catch (IllegalArgumentException ex) {
            return true;
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (lower.equals("editor.js") || lower.equals(".env") || lower.startsWith(".env.")) {
            return true;
        }
        for (String segment : lower.split("/")) {
            if (EXCLUDED_DIRS.contains(segment)) {
                return true;
            }
        }
        return false;
    }

    private static String safeName(String name) {
        String base = name == null ? "app" : name.trim().toLowerCase(Locale.ROOT);
        String cleaned = base.replaceAll("[\\\\/:*?\"<>|\\s]+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        return cleaned.isEmpty() ? "app" : cleaned;
    }

    public record Archive(String filename, byte[] content) {
    }
}
