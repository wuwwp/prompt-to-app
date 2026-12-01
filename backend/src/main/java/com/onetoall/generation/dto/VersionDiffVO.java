package com.onetoall.generation.dto;

import java.util.List;

/**
 * 两个版本之间的文件级差异，只包含发生变化或新增/删除的文件。
 */
public record VersionDiffVO(Integer versionNo, Integer baseVersionNo, List<DiffFileVO> files) {

    public record DiffFileVO(String path, String status, int added, int removed,
                             boolean truncated, List<DiffLineVO> lines) {
    }

    public record DiffLineVO(String type, String text) {
    }
}
