package com.onetoall.deploy.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import com.onetoall.deploy.dto.DeployVO;
import com.onetoall.deploy.entity.Deploy;
import com.onetoall.deploy.mapper.DeployMapper;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppVersionMapper;
import com.onetoall.generation.service.VersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 部署 = 把某个版本的快照写到独立目录，用 deployKey 换一个固定地址。
 * 目录一经写出不再修改，所以旧部署永远可访问；重新部署只是多一个目录。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployService {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";
    private static final int KEY_LENGTH = 12;
    private static final int MAX_KEY_ATTEMPTS = 5;
    private static final int LIST_LIMIT = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DeployMapper deployMapper;
    private final AppMapper appMapper;
    private final AppVersionMapper appVersionMapper;
    private final VersionService versionService;
    private final AppProperties properties;

    @Transactional
    public DeployVO deploy(Long appId, Long userId, Long versionId) {
        App app = appMapper.selectById(appId);
        if (app == null) {
            throw BusinessException.notFound("应用不存在");
        }
        AppVersion version = appVersionMapper.selectById(versionId);
        if (version == null || !appId.equals(version.getAppId())) {
            throw BusinessException.notFound("版本不存在");
        }
        if (Integer.valueOf(1).equals(version.getAbandoned())) {
            throw new BusinessException(HttpStatus.CONFLICT, "VERSION_ABANDONED",
                    "v" + version.getVersionNo() + " 已被作废，不能部署");
        }

        String key = nextKey();
        Path dir = root().resolve(key);
        try {
            writeTree(dir, versionService.snapshot(version));
        } catch (IOException ex) {
            deleteQuietly(dir);
            log.error("deploy write failed, appId={}, versionId={}", appId, versionId, ex);
            throw new GenerationException("DEPLOY_FAILED", "部署文件写入失败，请重试");
        }

        Deploy deploy = new Deploy();
        deploy.setAppId(appId);
        deploy.setVersionId(versionId);
        deploy.setDeployKey(key);
        deploy.setPath(dir.toString());
        deploy.setStatus(Deploy.STATUS_ACTIVE);
        deploy.setCreatedBy(userId);
        deploy.setCreatedAt(LocalDateTime.now());
        deployMapper.insert(deploy);

        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("deploy_key", key)
                .set("deployed_at", deploy.getCreatedAt()));

        return new DeployVO(deploy.getId(), versionId, version.getVersionNo(),
                key, url(key), deploy.getCreatedAt());
    }

    public List<DeployVO> list(Long appId) {
        List<Deploy> rows = deployMapper.selectList(Wrappers.<Deploy>lambdaQuery()
                .eq(Deploy::getAppId, appId)
                .orderByDesc(Deploy::getId)
                .last("limit " + LIST_LIMIT));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> versionIds = rows.stream().map(Deploy::getVersionId).distinct().toList();
        Map<Long, AppVersion> versions = appVersionMapper.selectBatchIds(versionIds).stream()
                .collect(Collectors.toMap(AppVersion::getId, Function.identity()));
        return rows.stream()
                .map(row -> new DeployVO(row.getId(), row.getVersionId(),
                        versionNo(versions.get(row.getVersionId())),
                        row.getDeployKey(), url(row.getDeployKey()), row.getCreatedAt()))
                .toList();
    }

    public String url(String key) {
        return stripTrailingSlash(baseUrl()) + "/apps/" + key + "/";
    }

    private static Integer versionNo(AppVersion version) {
        return version == null ? null : version.getVersionNo();
    }

    private String nextKey() {
        for (int attempt = 0; attempt < MAX_KEY_ATTEMPTS; attempt++) {
            String key = randomKey();
            boolean used = deployMapper.selectCount(Wrappers.<Deploy>lambdaQuery()
                    .eq(Deploy::getDeployKey, key)) > 0;
            if (!used && !Files.exists(root().resolve(key))) {
                return key;
            }
        }
        throw new GenerationException("DEPLOY_FAILED", "部署标识生成失败，请重试");
    }

    private static String randomKey() {
        StringBuilder builder = new StringBuilder(KEY_LENGTH);
        for (int i = 0; i < KEY_LENGTH; i++) {
            builder.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private Path root() {
        AppProperties.Deploy deploy = properties.deploy();
        String root = deploy == null || !StringUtils.hasText(deploy.root())
                ? "./data/deploy" : deploy.root();
        return Paths.get(root).toAbsolutePath().normalize();
    }

    private String baseUrl() {
        AppProperties.Deploy deploy = properties.deploy();
        String base = deploy == null || !StringUtils.hasText(deploy.baseUrl())
                ? properties.preview().baseUrl() : deploy.baseUrl();
        return StringUtils.hasText(base) ? base : "http://127.0.0.1:8081";
    }

    private static String stripTrailingSlash(String value) {
        String base = value.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    /**
     * 先写临时目录再整体改名，避免半成品目录被访问。
     * 文件路径必须是相对的、不含反斜杠，且解析后仍在目录内。
     */
    private static void writeTree(Path dir, Map<String, String> files) throws IOException {
        Path parent = dir.getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve("." + dir.getFileName() + ".tmp");
        deleteQuietly(tmp);
        Files.createDirectories(tmp);
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path target = resolveSafe(tmp, entry.getKey());
            if (target == null) {
                continue;
            }
            Files.createDirectories(target.getParent());
            Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
        }
        try {
            Files.move(tmp, dir, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, dir, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static Path resolveSafe(Path base, String path) {
        if (!StringUtils.hasText(path) || path.startsWith("/") || path.contains("\\")) {
            return null;
        }
        Path target = base.resolve(path).normalize();
        return target.startsWith(base) ? target : null;
    }

    private static void deleteQuietly(Path path) {
        try {
            if (Files.notExists(path)) {
                return;
            }
            try (var stream = Files.walk(path)) {
                stream.sorted(java.util.Comparator.reverseOrder()).forEach(item -> {
                    try {
                        Files.deleteIfExists(item);
                    } catch (IOException ignored) {
                        // 清理失败不影响主流程
                    }
                });
            }
        } catch (IOException ignored) {
            // 清理失败不影响主流程
        }
    }
}
