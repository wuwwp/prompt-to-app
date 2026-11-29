package com.onetoall.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.dto.AppCreateRequest;
import com.onetoall.app.dto.AppUpdateRequest;
import com.onetoall.app.dto.AppVO;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.api.CursorPage;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AppService {

    private final AppMapper appMapper;

    @Transactional
    public AppVO create(UserPrincipal principal, AppCreateRequest request) {
        App app = new App();
        app.setUserId(principal.id());
        app.setName(request.name());
        app.setDescription(StringUtils.hasText(request.description()) ? request.description() : "");
        app.setInitPrompt(request.initPrompt());
        app.setGenType("multi_file");
        app.setStatus("draft");
        app.setCoverUrl("");
        app.setDeleted(0);
        appMapper.insert(app);
        return AppVO.from(appMapper.selectById(app.getId()));
    }

    public PageResult<AppVO> page(UserPrincipal principal, Long cursor, int size) {
        int limit = CursorPage.clamp(size);
        LambdaQueryWrapper<App> query = Wrappers.lambdaQuery(App.class)
                .eq(App::getUserId, principal.id())
                .orderByDesc(App::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(App::getId, cursor);
        }
        List<App> rows = appMapper.selectList(query);
        return CursorPage.of(rows, size, App::getId, AppVO::from);
    }

    public AppVO get(UserPrincipal principal, Long id) {
        return AppVO.from(requireOwned(principal, id));
    }

    @Transactional
    public AppVO update(UserPrincipal principal, Long id, AppUpdateRequest request) {
        App app = requireOwned(principal, id);
        if (request.name() == null && request.description() == null) {
            return AppVO.from(app);
        }
        if (StringUtils.hasText(request.name())) {
            app.setName(request.name());
        }
        if (request.description() != null) {
            app.setDescription(request.description());
        }
        appMapper.updateById(app);
        App saved = appMapper.selectById(app.getId());
        if (saved == null) {
            throw BusinessException.notFound("应用不存在");
        }
        return AppVO.from(saved);
    }

    @Transactional
    public void delete(UserPrincipal principal, Long id) {
        requireOwned(principal, id);
        appMapper.deleteById(id);
    }

    private App requireOwned(UserPrincipal principal, Long id) {
        App app = appMapper.selectById(id);
        if (app == null) {
            throw BusinessException.notFound("应用不存在");
        }
        if (!principal.isAdmin() && !app.getUserId().equals(principal.id())) {
            throw BusinessException.notFound("应用不存在");
        }
        return app;
    }
}
