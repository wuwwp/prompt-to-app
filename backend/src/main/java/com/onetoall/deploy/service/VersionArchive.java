package com.onetoall.deploy.service;

import com.onetoall.common.exception.GenerationException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 下载的是纯净产物：只有生成的文件本身，不带编辑脚本、依赖与构建产物。
 */
@Component
public class VersionArchive {

    public byte[] zip(Map<String, String> files) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                if (excluded(entry.getKey())) {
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
        if (!StringUtils.hasText(path) || path.startsWith("/") || path.contains("\\")) {
            return true;
        }
        if (path.contains("..")) {
            return true;
        }
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        return lower.equals("editor.js")
                || lower.equals(".env")
                || lower.startsWith(".env.")
                || lower.startsWith(".git/")
                || lower.startsWith("node_modules/")
                || lower.startsWith("dist/")
                || lower.startsWith("build/")
                || lower.contains("/node_modules/")
                || lower.contains("/dist/")
                || lower.contains("/build/");
    }
}
