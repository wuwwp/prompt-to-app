package com.onetoall.generation.service;

import com.onetoall.common.exception.BusinessException;
import com.onetoall.generation.diff.LineDiff;
import com.onetoall.generation.dto.VersionDiffVO;
import com.onetoall.generation.dto.VersionDiffVO.DiffFileVO;
import com.onetoall.generation.dto.VersionDiffVO.DiffLineVO;
import com.onetoall.generation.entity.AppVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 版本对比：目标版本与它的上一个版本比较，返回变动文件与行级差异。
 */
@Service
@RequiredArgsConstructor
public class VersionDiffService {

    private static final int MAX_LINES_PER_FILE = 400;

    private final VersionService versionService;

    public VersionDiffVO diff(Long appId, Integer versionNo) {
        AppVersion target = versionService.find(appId, versionNo);
        if (target == null) {
            throw BusinessException.notFound("版本不存在");
        }
        AppVersion base = versionService.previous(appId, versionNo);
        Map<String, String> targetFiles = versionService.snapshot(target);
        Map<String, String> baseFiles = base == null ? Map.of() : versionService.snapshot(base);

        Set<String> paths = new TreeSet<>(baseFiles.keySet());
        paths.addAll(targetFiles.keySet());
        List<DiffFileVO> files = new ArrayList<>();
        for (String path : paths) {
            String before = baseFiles.get(path);
            String after = targetFiles.get(path);
            if (Objects.equals(before, after)) {
                continue;
            }
            String status = before == null ? "added" : after == null ? "removed" : "modified";
            files.add(fileDiff(path, status, before, after));
        }
        return new VersionDiffVO(versionNo, base == null ? null : base.getVersionNo(), files);
    }

    private DiffFileVO fileDiff(String path, String status, String before, String after) {
        List<LineDiff.Line> lines = LineDiff.compare(before, after);
        int added = 0;
        int removed = 0;
        for (LineDiff.Line line : lines) {
            if ("added".equals(line.type())) {
                added++;
            } else if ("removed".equals(line.type())) {
                removed++;
            }
        }
        boolean truncated = lines.size() > MAX_LINES_PER_FILE;
        List<DiffLineVO> visible = new ArrayList<>();
        for (LineDiff.Line line : lines.subList(0, Math.min(lines.size(), MAX_LINES_PER_FILE))) {
            visible.add(new DiffLineVO(line.type(), line.text()));
        }
        return new DiffFileVO(path, status, added, removed, truncated, visible);
    }
}
