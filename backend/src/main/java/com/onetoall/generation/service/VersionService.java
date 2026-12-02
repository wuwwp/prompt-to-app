package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.dto.VersionVO;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.mapper.AppVersionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 产物落盘的唯一入口：按 path + hash 把当前文件树补齐成新树，再写全量版本快照。
 * 只写变化的文件，未改动文件的数据库行与其 id 保持不变。
 * 检查不通过时不会调用本类，因此失败不会留下半成品。
 */
@Service
@RequiredArgsConstructor
public class VersionService {

    public static final String SOURCE_GENERATE = "generate";
    public static final String SOURCE_EDIT = "edit";
    public static final String SOURCE_ROLLBACK = "rollback";

    private static final TypeReference<Map<String, String>> MAP_TYPE = new TypeReference<>() {
    };

    private final AppMapper appMapper;
    private final AppFileMapper appFileMapper;
    private final AppVersionMapper appVersionMapper;
    private final ObjectMapper objectMapper;

    @Transactional
    public AppVersion save(Long appId, Long userId, Long taskId,
                           Map<String, String> files, String source) {
        return store(appId, userId, taskId, files, source, null);
    }

    private AppVersion store(Long appId, Long userId, Long taskId, Map<String, String> files,
                             String source, Integer sourceVersionNo) {
        App app = appMapper.selectOne(Wrappers.<App>lambdaQuery()
                .eq(App::getId, appId)
                .last("for update"));
        if (app == null) {
            throw new GenerationException("APP_NOT_FOUND", "应用已不存在，产物未保存");
        }

        AppVersion last = latest(appId);
        if (sourceVersionNo != null && isCurrent(last, sourceVersionNo)) {
            throw alreadyCurrent(sourceVersionNo);
        }

        FileDiff diff = diff(files, existingRows(appId));
        for (AppFile file : diff.inserts()) {
            file.setAppId(appId);
            appFileMapper.insert(file);
        }
        for (AppFile file : diff.updates()) {
            appFileMapper.update(null, Wrappers.<AppFile>lambdaUpdate()
                    .eq(AppFile::getId, file.getId())
                    .set(AppFile::getContent, file.getContent())
                    .set(AppFile::getHash, file.getHash()));
        }
        if (!diff.deleteIds().isEmpty()) {
            appFileMapper.delete(Wrappers.<AppFile>lambdaQuery()
                    .eq(AppFile::getAppId, appId)
                    .in(AppFile::getId, diff.deleteIds()));
        }

        int nextNo = last == null ? 1 : last.getVersionNo() + 1;

        AppVersion version = new AppVersion();
        version.setAppId(appId);
        version.setVersionNo(nextNo);
        version.setSource(source);
        version.setSourceVersionNo(sourceVersionNo);
        version.setTaskId(taskId);
        version.setSnapshot(objectMapper.writeValueAsString(files));
        version.setFileCount(files.size());
        version.setSizeBytes(diff.sizeBytes());
        version.setCreatedBy(userId);
        appVersionMapper.insert(version);

        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("status", App.STATUS_READY));
        return version;
    }

    private static boolean isCurrent(AppVersion latest, Integer versionNo) {
        return latest != null && latest.getVersionNo().equals(versionNo);
    }

    private static BusinessException alreadyCurrent(Integer versionNo) {
        return new BusinessException(HttpStatus.CONFLICT, "ALREADY_CURRENT",
                "v" + versionNo + " 就是当前版本，不需要回滚");
    }

    private List<AppFile> existingRows(Long appId) {
        return appFileMapper.selectList(Wrappers.<AppFile>lambdaQuery()
                .select(AppFile::getId, AppFile::getPath, AppFile::getHash)
                .eq(AppFile::getAppId, appId));
    }

    /**
     * 新树与现有行的差异：内容相同的不动，路径消失的删掉。
     * 单独抽出来是为了不碰数据库也能验证“未改动文件不会被重写”。
     */
    static FileDiff diff(Map<String, String> files, List<AppFile> existing) {
        Map<String, AppFile> byPath = existing.stream()
                .collect(Collectors.toMap(AppFile::getPath, file -> file,
                        (first, second) -> first, LinkedHashMap::new));
        List<AppFile> inserts = new ArrayList<>();
        List<AppFile> updates = new ArrayList<>();
        int sizeBytes = 0;
        for (Map.Entry<String, String> entry : files.entrySet()) {
            byte[] bytes = entry.getValue().getBytes(StandardCharsets.UTF_8);
            sizeBytes += bytes.length;
            String hash = sha256(bytes);
            AppFile row = byPath.remove(entry.getKey());
            if (row == null) {
                AppFile file = new AppFile();
                file.setPath(entry.getKey());
                file.setContent(entry.getValue());
                file.setHash(hash);
                inserts.add(file);
            } else if (!hash.equals(row.getHash())) {
                row.setContent(entry.getValue());
                row.setHash(hash);
                updates.add(row);
            }
        }
        List<Long> deleteIds = byPath.values().stream().map(AppFile::getId).toList();
        return new FileDiff(inserts, updates, deleteIds, sizeBytes);
    }

    record FileDiff(List<AppFile> inserts, List<AppFile> updates, List<Long> deleteIds,
                    int sizeBytes) {
    }

    public List<VersionVO> list(Long appId) {
        return appVersionMapper.selectList(Wrappers.<AppVersion>lambdaQuery()
                        .select(AppVersion::getId, AppVersion::getAppId, AppVersion::getVersionNo,
                                AppVersion::getSource, AppVersion::getSourceVersionNo,
                                AppVersion::getTaskId, AppVersion::getFileCount,
                                AppVersion::getSizeBytes, AppVersion::getCreatedAt)
                        .eq(AppVersion::getAppId, appId)
                        .eq(AppVersion::getAbandoned, 0)
                        .orderByDesc(AppVersion::getVersionNo)
                        .last("limit 50"))
                .stream().map(VersionVO::from).toList();
    }

    public AppVersion latest(Long appId) {
        return latest(appId, false);
    }

    /** 预览需要快照正文，这里的查询与 {@link #latest} 的区别就是多取 snapshot。 */
    public AppVersion latestWithSnapshot(Long appId) {
        return latest(appId, true);
    }

    private AppVersion latest(Long appId, boolean withSnapshot) {
        LambdaQueryWrapper<AppVersion> query = Wrappers.<AppVersion>lambdaQuery()
                .select(AppVersion::getId, AppVersion::getVersionNo, AppVersion::getFileCount)
                .eq(AppVersion::getAppId, appId)
                .orderByDesc(AppVersion::getVersionNo)
                .last("limit 1");
        if (withSnapshot) {
            query.select(AppVersion::getId, AppVersion::getVersionNo,
                    AppVersion::getFileCount, AppVersion::getSnapshot);
        }
        return appVersionMapper.selectOne(query);
    }

    /**
     * 回滚不移动指针：读取历史版本的快照，按当前版本号生成一个新版本。
     * 历史行保持不可变，部署与对比引用的旧版本始终有效。
     */
    @Transactional
    public AppVersion rollback(Long appId, Long userId, Integer versionNo) {
        AppVersion target = find(appId, versionNo);
        if (target == null) {
            throw new GenerationException("VERSION_NOT_FOUND", "版本不存在");
        }
        if (Integer.valueOf(1).equals(target.getAbandoned())) {
            throw new BusinessException(HttpStatus.CONFLICT, "VERSION_ABANDONED",
                    "v" + versionNo + " 已被重试作废，不能再回滚");
        }
        if (isCurrent(latest(appId), versionNo)) {
            throw alreadyCurrent(versionNo);
        }
        return store(appId, userId, null, snapshot(target), SOURCE_ROLLBACK, versionNo);
    }

    public Map<String, String> snapshot(AppVersion version) {
        return objectMapper.readValue(version.getSnapshot(), MAP_TYPE);
    }

    /**
     * 重试时把被放弃的版本标记作废：仍然可见、可对比，但不能回滚回来。
     * 区间是 [from, to)，不含本次重试刚生成的新版本。
     */
    @Transactional
    public void abandonBetween(Long appId, Integer fromVersionNo, Integer toVersionNo) {
        appVersionMapper.update(null, Wrappers.<AppVersion>lambdaUpdate()
                .eq(AppVersion::getAppId, appId)
                .ge(AppVersion::getVersionNo, fromVersionNo)
                .lt(AppVersion::getVersionNo, toVersionNo)
                .set(AppVersion::getAbandoned, 1));
    }

    /** 重试的起点：跳过已作废的版本，避免把被放弃的分支又接回来。 */
    public AppVersion previousActive(Long appId, Integer versionNo) {
        return previous(appId, versionNo, false);
    }

    public AppVersion previous(Long appId, Integer versionNo) {
        return previous(appId, versionNo, true);
    }

    private AppVersion previous(Long appId, Integer versionNo, boolean withSnapshot) {
        LambdaQueryWrapper<AppVersion> query = Wrappers.<AppVersion>lambdaQuery()
                .select(AppVersion::getId, AppVersion::getVersionNo)
                .eq(AppVersion::getAppId, appId)
                .lt(AppVersion::getVersionNo, versionNo)
                .eq(AppVersion::getAbandoned, 0)
                .orderByDesc(AppVersion::getVersionNo)
                .last("limit 1");
        if (withSnapshot) {
            query.select(AppVersion::getId, AppVersion::getVersionNo, AppVersion::getSnapshot);
        }
        return appVersionMapper.selectOne(query);
    }

    public AppVersion findById(Long id) {
        return appVersionMapper.selectById(id);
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

    public static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }
}
