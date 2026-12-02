package com.onetoall.deploy.service;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeployServiceTest {

    private static final String HTML = "<!doctype html><html><body><h1>部署</h1></body></html>";
    private static final String CSS = "body { color: #333; }";

    @TempDir
    Path tempDir;

    private DeployMapper deployMapper;
    private AppMapper appMapper;
    private AppVersionMapper appVersionMapper;
    private VersionService versionService;
    private DeployService deployService;

    @BeforeEach
    void setUp() {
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
        deployService = new DeployService(deployMapper, appMapper, appVersionMapper,
                versionService, properties);

        App app = new App();
        app.setId(1L);
        app.setName("示例");
        when(appMapper.selectById(1L)).thenReturn(app);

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
    void writesSnapshotToItsOwnDirectory() throws IOException {
        DeployVO result = deployService.deploy(1L, 2L, 10L);

        assertThat(result.deployKey()).matches("[0-9a-z]{12}");
        assertThat(result.url()).isEqualTo("http://deploy.test/apps/" + result.deployKey() + "/");
        Path dir = tempDir.resolve(result.deployKey());
        assertThat(Files.readString(dir.resolve("index.html"))).isEqualTo(HTML);
        assertThat(Files.readString(dir.resolve("style.css"))).isEqualTo(CSS);
    }

    @Test
    void eachDeployGetsANewKey() {
        DeployVO first = deployService.deploy(1L, 2L, 10L);
        DeployVO second = deployService.deploy(1L, 2L, 10L);

        assertThat(first.deployKey()).isNotEqualTo(second.deployKey());
        assertThat(Files.exists(tempDir.resolve(first.deployKey()))).isTrue();
        assertThat(Files.exists(tempDir.resolve(second.deployKey()))).isTrue();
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

    @Test
    void resolveSafeRejectsTraversal() {
        Path base = tempDir.resolve("base");
        assertThat(DeployService.resolveSafe(base, "index.html")).isEqualTo(base.resolve("index.html"));
        assertThat(DeployService.resolveSafe(base, "../evil.html")).isNull();
        assertThat(DeployService.resolveSafe(base, "/etc/passwd")).isNull();
        assertThat(DeployService.resolveSafe(base, "a\\\\b.html")).isNull();
        assertThat(DeployService.resolveSafe(base, "sub/../../evil.html")).isNull();
    }
}
