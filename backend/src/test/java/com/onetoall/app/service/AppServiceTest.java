package com.onetoall.app.service;

import com.onetoall.app.dto.AppCreateRequest;
import com.onetoall.app.dto.AppUpdateRequest;
import com.onetoall.app.dto.AppVO;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.guard.InputGuard;
import com.onetoall.metrics.OperationMetrics;
import com.onetoall.support.TestAppProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppServiceTest {

    private final AppMapper appMapper = mock(AppMapper.class);
    private final AppService appService = new AppService(appMapper,
            new InputGuard(TestAppProperties.defaults(),
                    new OperationMetrics(new SimpleMeterRegistry())));
    private final UserPrincipal owner = new UserPrincipal(1L, "alice", "user");
    private final UserPrincipal other = new UserPrincipal(2L, "bob", "user");
    private final UserPrincipal admin = new UserPrincipal(9L, "admin", "admin");

    @Test
    void createSetsDefaultsAndReturnsStoredRow() {
        when(appMapper.insert(any(App.class))).thenAnswer(invocation -> {
            App app = invocation.getArgument(0);
            app.setId(10L);
            return 1;
        });
        App stored = app(10L, 1L, "todo");
        stored.setCreatedAt(LocalDateTime.now());
        when(appMapper.selectById(10L)).thenReturn(stored);

        AppVO vo = appService.create(owner, new AppCreateRequest("todo", "做一个待办", null));

        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appMapper).insert(captor.capture());
        assertThat(captor.getValue().getGenType()).isEqualTo("multi_file");
        assertThat(captor.getValue().getStatus()).isEqualTo("draft");
        assertThat(captor.getValue().getUserId()).isEqualTo(1L);
        assertThat(vo.id()).isEqualTo(10L);
        assertThat(vo.createdAt()).isNotNull();
    }

    @Test
    void pageReturnsLimitAndNextCursor() {
        App a = app(5L, 1L, "a");
        App b = app(4L, 1L, "b");
        App c = app(3L, 1L, "c");
        when(appMapper.selectList(any())).thenReturn(List.of(a, b, c));

        PageResult<AppVO> page = appService.page(owner, null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.nextCursor()).isEqualTo("4");
    }

    @Test
    void otherUserCannotReadApp() {
        when(appMapper.selectById(5L)).thenReturn(app(5L, 1L, "a"));

        assertThatThrownBy(() -> appService.get(other, 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("应用不存在");
    }

    @Test
    void adminCanReadAnyApp() {
        when(appMapper.selectById(5L)).thenReturn(app(5L, 1L, "a"));

        AppVO vo = appService.get(admin, 5L);

        assertThat(vo.id()).isEqualTo(5L);
    }

    @Test
    void updateReturnsNotFoundWhenAppDisappearsAfterWrite() {
        App existing = app(5L, 1L, "a");
        when(appMapper.selectById(5L)).thenReturn(existing, null);
        when(appMapper.updateById(any(App.class))).thenReturn(0);

        assertThatThrownBy(() -> appService.update(owner, 5L, new AppUpdateRequest("new", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("应用不存在");
    }

    @Test
    void otherUserCannotDeleteApp() {
        when(appMapper.selectById(5L)).thenReturn(app(5L, 1L, "a"));

        assertThatThrownBy(() -> appService.delete(other, 5L))
                .isInstanceOf(BusinessException.class);
    }

    private App app(Long id, Long userId, String name) {
        App app = new App();
        app.setId(id);
        app.setUserId(userId);
        app.setName(name);
        app.setInitPrompt("prompt");
        app.setGenType("multi_file");
        app.setStatus("draft");
        app.setDeleted(0);
        return app;
    }
}
