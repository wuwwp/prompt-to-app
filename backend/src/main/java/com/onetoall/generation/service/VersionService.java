package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.dto.VersionVO;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.mapper.AppVersionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 一次生成的成功产物在这里落盘：先替换当前文件树，再写全量版本快照。
 * 检查不通过时不会调用本类，因此失败不会留下半成品。
 */
@Service
@RequiredArgsConstructor
public class VersionService {

    public static final String SOURCE_GENERATE = "generate";

    private final AppMapper appMapper;
    private final AppFileMapper appFileMapper;
    private final AppVersionMapper appVersionMapper;
    private final ObjectMapper objectMapper;

    @Transactional
    public AppVersion save(Long appId, Long userId, Long taskId, Map<String, String> files) {
        App app = appMapper.selectOne(Wrappers.<App>lambdaQuery()
                .eq(App::getId, appId)
                .last("for update"));
        if (app == null) {
            throw new GenerationException("APP_NOT_FOUND", "应用已不存在，产物未保存");
        }

        appFileMapper.delete(Wrappers.<AppFile>lambdaQuery().eq(AppFile::getAppId, appId));
        int sizeBytes = 0;
        for (Map.Entry<String, String> entry : files.entrySet()) {
            AppFile file = new AppFile();
            file.setAppId(appId);
            file.setPath(entry.getKey());
            file.setContent(entry.getValue());
            file.setHash(sha256(entry.getValue()));
            appFileMapper.insert(file);
            sizeBytes += entry.getValue().getBytes(StandardCharsets.UTF_8).length;
        }

        AppVersion last = appVersionMapper.selectOne(Wrappers.<AppVersion>lambdaQuery()
                .eq(AppVersion::getAppId, appId)
                .orderByDesc(AppVersion::getVersionNo)
                .last("limit 1"));
        int nextNo = last == null ? 1 : last.getVersionNo() + 1;

        AppVersion version = new AppVersion();
        version.setAppId(appId);
        version.setVersionNo(nextNo);
        version.setSource(SOURCE_GENERATE);
        version.setTaskId(taskId);
        version.setSnapshot(objectMapper.writeValueAsString(files));
        version.setFileCount(files.size());
        version.setSizeBytes(sizeBytes);
        version.setCreatedBy(userId);
        appVersionMapper.insert(version);

        app.setStatus("ready");
        appMapper.updateById(app);
        return version;
    }

    public List<VersionVO> list(Long appId) {
        return appVersionMapper.selectList(Wrappers.<AppVersion>lambdaQuery()
                        .select(AppVersion::getId, AppVersion::getAppId, AppVersion::getVersionNo,
                                AppVersion::getSource, AppVersion::getTaskId,
                                AppVersion::getFileCount, AppVersion::getSizeBytes,
                                AppVersion::getCreatedAt)
                        .eq(AppVersion::getAppId, appId)
                        .orderByDesc(AppVersion::getVersionNo)
                        .last("limit 50"))
                .stream().map(VersionVO::from).toList();
    }

    public AppVersion latest(Long appId) {
        return appVersionMapper.selectOne(Wrappers.<AppVersion>lambdaQuery()
                .eq(AppVersion::getAppId, appId)
                .orderByDesc(AppVersion::getVersionNo)
                .last("limit 1"));
    }

    public AppVersion find(Long appId, Integer versionNo) {
        return appVersionMapper.selectOne(Wrappers.<AppVersion>lambdaQuery()
                .eq(AppVersion::getAppId, appId)
                .eq(AppVersion::getVersionNo, versionNo)
                .last("limit 1"));
    }

    public List<AppFile> files(Long appId) {
        return appFileMapper.selectList(Wrappers.<AppFile>lambdaQuery()
                .select(AppFile::getId, AppFile::getAppId, AppFile::getPath,
                        AppFile::getContent, AppFile::getHash, AppFile::getUpdatedAt)
                .eq(AppFile::getAppId, appId)
                .orderByAsc(AppFile::getPath));
    }

    public static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }
}
