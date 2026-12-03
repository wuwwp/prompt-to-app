package com.onetoall.deploy.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import com.onetoall.deploy.DeployKeys;
import com.onetoall.deploy.dto.DeployVO;
import com.onetoall.deploy.entity.Deploy;
import com.onetoall.deploy.mapper.DeployMapper;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppVersionMapper;
import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.service.VersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 发布 = 把版本快照写成新目录，再切换应用上的“当前发布”。
 * 地址按应用固定（app.deploy_key），内容跟随 current_deploy_id；
 * 切换是一次数据库更新，访问方只会看到完整的旧版或完整的新版。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployService {

    private static final int MAX_KEY_ATTEMPTS = 5;
    private static final int LIST_LIMIT = 20;
    private static final long SITE_CACHE_NANOS = Duration.ofSeconds(30).toNanos();

    private final DeployMapper deployMapper;
    private final AppMapper appMapper;
    private final AppVersionMapper appVersionMapper;
    private final VersionService versionService;
    private final TransactionTemplate transactionTemplate;
    private final AppProperties properties;

    /** 已发布站点是公开端点，按 key 缓存解析结果，避免每个资源请求查两次库。 */
    private final Map<String, CachedSite> siteCache = new ConcurrentHashMap<>();

    public DeployVO deploy(Long appId, Long userId, Long versionId) {
        AppVersion version = appVersionMapper.selectById(versionId);
        if (version == null || !appId.equals(version.getAppId())) {
            throw BusinessException.notFound("版本不存在");
        }
        if (version.isAbandoned()) {
            throw new BusinessException(HttpStatus.CONFLICT, "VERSION_ABANDONED",
                    "v" + version.getVersionNo() + " 已被作废，不能发布");
        }

        String publishKey = nextPublishKey();
        Path dir = root().resolve(publishKey);
        try {
            writeTree(dir, versionService.snapshot(version));
        } catch (IOException ex) {
            log.error("deploy write failed, appId={}, versionId={}", appId, versionId, ex);
            throw new GenerationException("DEPLOY_FAILED", "发布文件写入失败，请重试");
        }

        Deploy deploy = new Deploy();
        deploy.setAppId(appId);
        deploy.setVersionId(versionId);
        deploy.setDeployKey(publishKey);
        deploy.setPath(dir.toString());
        deploy.setStatus(Deploy.STATUS_ACTIVE);
        deploy.setCreatedBy(userId);
        deploy.setCreatedAt(LocalDateTime.now());

        DeploySwitch switched;
        try {
            switched = transactionTemplate.execute(status -> switchTo(appId, deploy));
        } catch (RuntimeException ex) {
            deleteQuietly(dir);
            throw ex;
        }

        siteCache.remove(switched.publicKey());
        if (switched.previousDeployId() != null) {
            cleanupDeploy(switched.previousDeployId());
        }
        return new DeployVO(deploy.getId(), versionId, version.getVersionNo(),
                deploy.getCreatedAt(), true, fixedUrl(switched.publicKey()));
    }

    private DeploySwitch switchTo(Long appId, Deploy deploy) {
        App app = requireApp(appId);
        String publicKey = DeployKeys.isValid(app.getDeployKey())
                ? app.getDeployKey() : nextPublicKey();
        deployMapper.insert(deploy);
        appMapper.update(null, Wrappers.<App>update()
                .eq("id", appId)
                .set("deploy_key", publicKey)
                .set("deployed_at", deploy.getCreatedAt())
                .set("current_deploy_id", deploy.getId()));
        return new DeploySwitch(app.getCurrentDeployId(), publicKey);
    }

    /** 下线只清掉“当前发布”，地址保留；重新发布即可恢复。 */
    public boolean offline(App app) {
        Long previousId = app.getCurrentDeployId();
        if (previousId == null) {
            return false;
        }
        appMapper.update(null, Wrappers.<App>update()
                .eq("id", app.getId())
                .set("current_deploy_id", null)
                .set("deployed_at", null));
        siteCache.remove(app.getDeployKey());
        cleanupDeploy(previousId);
        return true;
    }

    public List<DeployVO> list(App app) {
        Long currentId = app.getCurrentDeployId();
        String currentUrl = DeployKeys.isValid(app.getDeployKey())
                ? fixedUrl(app.getDeployKey()) : null;

        List<Deploy> rows = deployMapper.selectList(Wrappers.<Deploy>lambdaQuery()
                .eq(Deploy::getAppId, app.getId())
                .orderByDesc(Deploy::getId)
                .last("limit " + LIST_LIMIT));
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> versionIds = rows.stream().map(Deploy::getVersionId).distinct().toList();
        Map<Long, Integer> versionNos = appVersionMapper.selectList(Wrappers.<AppVersion>lambdaQuery()
                        .select(AppVersion::getId, AppVersion::getVersionNo)
                        .in(AppVersion::getId, versionIds))
                .stream().collect(Collectors.toMap(AppVersion::getId, AppVersion::getVersionNo));
        return rows.stream()
                .map(row -> {
                    boolean current = row.getId().equals(currentId);
                    return new DeployVO(row.getId(), row.getVersionId(),
                            versionNos.get(row.getVersionId()),
                            row.getCreatedAt(), current, current ? currentUrl : null);
                })
                .toList();
    }

    /** 访客按应用固定标识找当前发布：找不到 404，找不到当前发布 410。 */
    public DeployedSite resolve(String publicKey) {
        if (!DeployKeys.isValid(publicKey)) {
            return DeployedSite.notFound();
        }
        CachedSite cached = siteCache.get(publicKey);
        if (cached != null && System.nanoTime() < cached.expiresAt()) {
            return cached.site();
        }
        DeployedSite site = loadSite(publicKey);
        siteCache.put(publicKey, new CachedSite(site, System.nanoTime() + SITE_CACHE_NANOS));
        return site;
    }

    private DeployedSite loadSite(String publicKey) {
        App app = appMapper.selectOne(Wrappers.<App>lambdaQuery()
                .select(App::getId, App::getCurrentDeployId)
                .eq(App::getDeployKey, publicKey)
                .last("limit 1"));
        if (app == null) {
            return DeployedSite.notFound();
        }
        if (app.getCurrentDeployId() == null) {
            return DeployedSite.offline();
        }
        Deploy deploy = deployMapper.selectById(app.getCurrentDeployId());
        if (deploy == null) {
            return DeployedSite.offline();
        }
        Path path = safePath(deploy.getPath());
        if (path == null || !Files.isDirectory(path)) {
            return DeployedSite.offline();
        }
        return DeployedSite.active(path);
    }

    private String fixedUrl(String publicKey) {
        return properties.deploy().resolvedBaseUrl(properties.preview().baseUrl())
                + "/apps/" + publicKey + "/";
    }

    private App requireApp(Long appId) {
        App app = appMapper.selectById(appId);
        if (app == null) {
            throw BusinessException.notFound("应用不存在");
        }
        return app;
    }

    private void cleanupDeploy(Long deployId) {
        Deploy deploy = deployMapper.selectById(deployId);
        if (deploy != null) {
            deleteQuietly(safePath(deploy.getPath()));
        }
    }

    private String nextPublishKey() {
        Path root = root();
        return nextKey(key -> deployMapper.selectCount(Wrappers.<Deploy>lambdaQuery()
                        .eq(Deploy::getDeployKey, key)) > 0
                        || Files.exists(root.resolve(key)),
                "发布标识生成失败，请重试");
    }

    private String nextPublicKey() {
        return nextKey(key -> appMapper.selectCount(Wrappers.<App>lambdaQuery()
                .eq(App::getDeployKey, key)) > 0, "地址标识生成失败，请重试");
    }

    private String nextKey(Predicate<String> taken, String failureMessage) {
        for (int attempt = 0; attempt < MAX_KEY_ATTEMPTS; attempt++) {
            String key = DeployKeys.generate();
            if (!taken.test(key)) {
                return key;
            }
        }
        throw new GenerationException("DEPLOY_FAILED", failureMessage);
    }

    private Path root() {
        return properties.deploy().resolvedRoot();
    }

    private Path safePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Path path = Path.of(raw).toAbsolutePath().normalize();
        return path.startsWith(root()) ? path : null;
    }

    /**
     * 先写临时目录再整体改名，避免半成品目录被访问。
     * 路径复用生成阶段的唯一定义，非法路径直接丢弃。
     */
    private static void writeTree(Path dir, Map<String, String> files) throws IOException {
        Path parent = dir.getParent();
        Files.createDirectories(parent);
        Path tmp = parent.resolve("." + dir.getFileName() + ".tmp");
        deleteQuietly(tmp);
        try {
            Files.createDirectories(tmp);
            for (Map.Entry<String, String> entry : files.entrySet()) {
                String path;
                try {
                    path = FilePaths.normalize(entry.getKey());
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                Path target = tmp.resolve(path);
                Files.createDirectories(target.getParent());
                Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
            }
            try {
                Files.move(tmp, dir, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, dir, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException ex) {
            deleteQuietly(tmp);
            throw ex;
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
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

    private record DeploySwitch(Long previousDeployId, String publicKey) {
    }

    private record CachedSite(DeployedSite site, long expiresAt) {
    }

    public record DeployedSite(Status status, Path path) {

        public enum Status {
            ACTIVE, OFFLINE, NOT_FOUND
        }

        static DeployedSite active(Path path) {
            return new DeployedSite(Status.ACTIVE, path);
        }

        static DeployedSite offline() {
            return new DeployedSite(Status.OFFLINE, null);
        }

        static DeployedSite notFound() {
            return new DeployedSite(Status.NOT_FOUND, null);
        }
    }
}
