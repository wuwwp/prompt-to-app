package com.onetoall.deploy.service;

import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppVersionMapper;
import com.onetoall.generation.service.VersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class VersionArchiveService {

    private final AppVersionMapper appVersionMapper;
    private final AppMapper appMapper;
    private final VersionService versionService;
    private final VersionArchive archive;

    public Archive build(Long versionId) {
        AppVersion version = appVersionMapper.selectById(versionId);
        if (version == null) {
            throw BusinessException.notFound("版本不存在");
        }
        App app = appMapper.selectById(version.getAppId());
        if (app == null) {
            throw BusinessException.notFound("应用不存在");
        }
        byte[] content = archive.zip(versionService.snapshot(version));
        return new Archive(safeName(app.getName()) + "-v" + version.getVersionNo() + ".zip", content);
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
