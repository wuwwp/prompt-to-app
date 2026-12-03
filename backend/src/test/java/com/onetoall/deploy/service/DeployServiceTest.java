package com.onetoall.deploy.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.config.AppProperties;
import com.onetoall.deploy.dto.DeployVO;
import com.onetoall.deploy.entity.Deploy;
import com.onetoall.deploy.mapper.DeployMapper;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppVersionMapper;
import com.onetoall.generation.service.VersionService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeployServiceTest {

    private static final String HTML = "<!doctype html><html><body><h1>发布</h1></body></html>";
    private static final String CSS = "body { color: #333; }";
    private static final String PUBLIC_KEY = "abcdef123456";

    @TempDir
    Path tempDir;

    private DeployMapper deployMapper;
    private AppMapper appMapper;
    private AppVersionMapper appVersionMapper;
    private VersionService versionService;
    private DeployService deployService;
    private App app;

    @BeforeEach
    void setUp() {
        // 单测里没有 Spring 容器，手动初始化 Lambda 字段缓存
        MybatisConfiguration configuration = new MybatisConfiguration();
        for (Class<?> entity : new Class<?>[]{App.class, Deploy.class, AppVersion.class}) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), entity);
        }
        deployMapper = mock(DeployMapper.class);
        appMapper = mock(AppMapper.class);
        appVersionMapper = mock(AppVersionMapper.class);
        versionService = mock(VersionService.class);
        AppProperties properties = new AppProperties(
                new AppProperties.Jwt("secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy(tempDir.toString(), "http://deploy.test"));
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(mock(PlatformTransactionManager.class));
        deployService = new DeployService(deployMapper, appMapper, appVersionMapper,
                versionService, transactionTemplate, properties);

        app = new App();
        app.setId(1L);
        app.setDeployKey(PUBLIC_KEY);
        app.setCurrentDeployId(55L);
        when(appMapper.selectById(1L)).thenReturn(app);
        when(appMapper.selectCount(any())).thenReturn(0L);

        AppVersion version = new AppVersion();
        version.setId(10L);
        version.setAppId(1L);
        version.setVersionNo(3);
        version.setAbandoned(0);
        when(appVersionMapper.selectById(10L)).thenReturn(version);
        when(versionService.snapshot(version)).thenReturn(Map.of("index.html", HTML, "style.css", CSS));

        when(deployMapper.selectCount(any())).thenReturn(0L);
        when(deployMapper.insert(any(Deploy.class))).thenAnswer(invocation -> {
            invocation.<Deploy>getArgument(0).setId(99L);
            return 1;
        });
    }

    @Test
    void publishesToTheFixedAppAddress() throws IOException {
        DeployVO result = deployService.deploy(1L, 2L, 10L);

        assertThat(result.url()).isEqualTo("http://deploy.test/apps/" + PUBLIC_KEY + "/");
        assertThat(result.current()).isTrue();
        Path dir = publicDirOf(result);
        assertThat(Files.readString(dir.resolve("index.html"))).isEqualTo(HTML);
        assertThat(Files.readString(dir.resolve("style.css"))).isEqualTo(CSS);
    }

    @Test
    void generatesAPublicKeyWhenTheAppHasNone() {
        app.setDeployKey(null);

        DeployVO result = deployService.deploy(1L, 2L, 10L);

        assertThat(result.url()).matches("http://deploy\\.test/apps/[0-9a-z]{12}/");
    }

    @Test
    void keepsTheSameAddressAcrossPublishes() {
        DeployVO first = deployService.deploy(1L, 2L, 10L);
        DeployVO second = deployService.deploy(1L, 2L, 10L);

        assertThat(second.url()).isEqualTo(first.url());
    }

    @Test
    void offlineClearsCurrentDeployAndRemovesTheDirectory() throws IOException {
        Path oldDir = tempDir.resolve("old-site");
        Files.createDirectories(oldDir);
        Files.writeString(oldDir.resolve("index.html"), HTML);

        Deploy old = new Deploy();
        old.setId(55L);
        old.setPath(oldDir.toString());
        old.setStatus(Deploy.STATUS_ACTIVE);
        when(deployMapper.selectById(55L)).thenReturn(old);

        assertThat(deployService.offline(1L)).isTrue();
        assertThat(Files.exists(oldDir)).isFalse();
        verify(appMapper).update(isNull(), any());
    }

    @Test
    void resolveReturnsTheCurrentDeployDirectory() throws IOException {
        Path site = tempDir.resolve("site");
        Files.createDirectories(site);
        Deploy deploy = new Deploy();
        deploy.setId(55L);
        deploy.setPath(site.toString());
        deploy.setStatus(Deploy.STATUS_ACTIVE);
        when(appMapper.selectOne(any())).thenReturn(app);
        when(deployMapper.selectById(55L)).thenReturn(deploy);

        DeployService.DeployedSite result = deployService.resolve(PUBLIC_KEY);

        assertThat(result.status()).isEqualTo(DeployService.DeployedSite.Status.ACTIVE);
        assertThat(result.path()).isEqualTo(site);
    }

    @Test
    void resolveReturnsOfflineWhenNoCurrentDeploy() {
        App idle = new App();
        idle.setCurrentDeployId(null);
        when(appMapper.selectOne(any())).thenReturn(idle);

        DeployService.DeployedSite result = deployService.resolve(PUBLIC_KEY);

        assertThat(result.status()).isEqualTo(DeployService.DeployedSite.Status.OFFLINE);
    }

    @Test
    void resolveReturnsNotFoundForUnknownKey() {
        when(appMapper.selectOne(any())).thenReturn(null);

        DeployService.DeployedSite result = deployService.resolve(PUBLIC_KEY);

        assertThat(result.status()).isEqualTo(DeployService.DeployedSite.Status.NOT_FOUND);
    }

    @Test
    void refusesAbandonedVersion() {
        AppVersion abandoned = new AppVersion();
        abandoned.setId(11L);
        abandoned.setAppId(1L);
        abandoned.setVersionNo(4);
        abandoned.setAbandoned(1);
        when(appVersionMapper.selectById(11L)).thenReturn(abandoned);

        assertThatThrownBy(() -> deployService.deploy(1L, 2L, 11L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("作废");
    }

    @Test
    void refusesVersionFromAnotherApp() {
        AppVersion other = new AppVersion();
        other.setId(12L);
        other.setAppId(2L);
        other.setVersionNo(1);
        other.setAbandoned(0);
        when(appVersionMapper.selectById(12L)).thenReturn(other);

        assertThatThrownBy(() -> deployService.deploy(1L, 2L, 12L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void refusesMissingVersion() {
        assertThatThrownBy(() -> deployService.deploy(1L, 2L, 404L))
                .isInstanceOf(BusinessException.class);
    }

    private Path publicDirOf(DeployVO result) throws IOException {
        try (var stream = Files.list(tempDir)) {
            return stream.filter(Files::isDirectory)
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .findFirst()
                    .orElseThrow();
        }
    }
}
