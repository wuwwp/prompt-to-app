package com.onetoall.generation.vue;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Vue 产物的目录约定：版本根目录是构建后的 dist，源码放在 source/ 下。
 * 所有判断与拼装都从这里取，避免生成、编辑、下载各写一套前缀。
 */
public final class VueFiles {

    public static final String SOURCE_PREFIX = "source/";
    public static final String SRC_PREFIX = "src/";

    /** 模板固定文件，平台维护，模型不能生成或修改。 */
    public static final Set<String> FIXED_FILES = Set.of("src/main.ts", "src/env.d.ts");

    private VueFiles() {
    }

    public static boolean isVue(Map<String, String> files) {
        return files != null && files.keySet().stream()
                .anyMatch(path -> path.startsWith(SOURCE_PREFIX + SRC_PREFIX));
    }

    /** 源码路径（src/...），不包含 source/package.json 这类构建配置。 */
    public static Set<String> sourcePaths(Map<String, String> files) {
        Set<String> paths = new LinkedHashSet<>();
        if (files == null) {
            return paths;
        }
        for (String path : files.keySet()) {
            if (path.startsWith(SOURCE_PREFIX + SRC_PREFIX)) {
                paths.add(path.substring(SOURCE_PREFIX.length()));
            }
        }
        return paths;
    }

    /** 取出可编辑的源码：source/src/... → src/...，构建配置不交给模型。 */
    public static Map<String, String> editableSources(Map<String, String> files) {
        Map<String, String> sources = new LinkedHashMap<>();
        if (files == null) {
            return sources;
        }
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (entry.getKey().startsWith(SOURCE_PREFIX + SRC_PREFIX)) {
                sources.put(entry.getKey().substring(SOURCE_PREFIX.length()), entry.getValue());
            }
        }
        return sources;
    }

    /** 只保留 source/ 下的文件，用于从版本快照里取 Vue 源码。 */
    public static Map<String, String> onlySources(Map<String, String> files) {
        Map<String, String> sources = new LinkedHashMap<>();
        if (files == null) {
            return sources;
        }
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (entry.getKey().startsWith(SOURCE_PREFIX)) {
                sources.put(entry.getKey(), entry.getValue());
            }
        }
        return sources;
    }

    /** dist + 构建时保存的源码 + 修复循环里最新的源码，一次拼成完整版本文件树。 */
    public static Map<String, String> combine(VueBuildService.BuildResult built,
                                              Map<String, String> latestSources) {
        Map<String, String> files = new LinkedHashMap<>(built.dist());
        files.putAll(built.sources());
        for (Map.Entry<String, String> entry : latestSources.entrySet()) {
            if (entry.getKey().startsWith(SRC_PREFIX)) {
                files.put(SOURCE_PREFIX + entry.getKey(), entry.getValue());
            }
        }
        return files;
    }
}
