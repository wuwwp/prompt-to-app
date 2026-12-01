package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.generation.entity.AppFile;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.mapper.AppFileMapper;
import com.onetoall.generation.mapper.AppVersionMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VersionServiceRollbackTest {

    private AppMapper appMapper;
    private AppFileMapper appFileMapper;
    private AppVersionMapper appVersionMapper;
    private VersionService versionService;

    @BeforeEach
    void setUp() {
        // 单测里没有 Spring 容器，手动初始化 Lambda 字段缓存
        MybatisConfiguration configuration = new MybatisConfiguration();
        for (Class<?> entity : new Class<?>[]{App.class, AppFile.class, AppVersion.class}) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), entity);
        }
        appMapper = mock(AppMapper.class);
        appFileMapper = mock(AppFileMapper.class);
        appVersionMapper = mock(AppVersionMapper.class);
        versionService = new VersionService(appMapper, appFileMapper, appVersionMapper,
                new ObjectMapper());
        when(appMapper.selectOne(any())).thenReturn(new App());
    }

    @Test
    void rollingBackToTheCurrentVersionIsRejected() {
        AppVersion target = version(3, 3);
        AppVersion latest = version(3, 3);
        when(appVersionMapper.selectOne(any())).thenReturn(target, latest);

        assertThatThrownBy(() -> versionService.rollback(1L, 2L, 3))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不需要回滚");
        verify(appVersionMapper, never()).insert(any(AppVersion.class));
    }

    @Test
    void abandonedVersionCannotBeRolledBack() {
        AppVersion target = version(2, 2);
        target.setAbandoned(1);
        when(appVersionMapper.selectOne(any())).thenReturn(target);

        assertThatThrownBy(() -> versionService.rollback(1L, 2L, 2))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("作废");
    }

    @Test
    void rollingBackOlderVersionRecordsWhereItCameFrom() {
        AppVersion target = version(2, 2);
        target.setSnapshot("{\"index.html\":\"<p>old</p>\"}");
        AppVersion latest = version(3, 3);
        when(appVersionMapper.selectOne(any())).thenReturn(target, latest);
        when(appVersionMapper.insert(any(AppVersion.class))).thenAnswer(invocation -> {
            AppVersion saved = invocation.getArgument(0);
            saved.setId(9L);
            return 1;
        });

        AppVersion created = versionService.rollback(1L, 2L, 2);

        assertThat(created.getVersionNo()).isEqualTo(4);
        assertThat(created.getSource()).isEqualTo(VersionService.SOURCE_ROLLBACK);
        assertThat(created.getSourceVersionNo()).isEqualTo(2);
    }

    private static AppVersion version(int id, int versionNo) {
        AppVersion version = new AppVersion();
        version.setId((long) id);
        version.setVersionNo(versionNo);
        return version;
    }
}
