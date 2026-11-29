package com.onetoall.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.dto.AppCreateRequest;
import com.onetoall.app.dto.AppUpdateRequest;
import com.onetoall.app.dto.AppVO;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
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

    private static final int MAX_PAGE_SIZE = 50;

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
        int limit = Math.clamp(size, 1, MAX_PAGE_SIZE);
        LambdaQueryWrapper<App> query = Wrappers.lambdaQuery(App.class)
                .eq(App::getUserId, principal.id())
                .orderByDesc(App::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(App::getId, cursor);
        }
        List<App> rows = appMapper.selectList(query);
        boolean hasMore = rows.size() > limit;
        if (hasMore) {
            rows = rows.subList(0, limit);
        }
        String nextCursor = hasMore ? String.valueOf(rows.get(rows.size() - 1).getId()) : null;
        return new PageResult<>(rows.stream().map(AppVO::from).toList(), nextCursor);
    }

    public AppVO get(UserPrincipal principal, Long id) {
        return AppVO.from(requireOwned(principal, id));
    }

    @Transactional
    public AppVO update(UserPrincipal principal, Long id, AppUpdateRequest request) {
        App app = requireOwned(principal, id);
        if (StringUtils.hasText(request.name())) {
            app.setName(request.name());
        }
        if (request.description() != null) {
            app.setDescription(request.description());
        }
        appMapper.updateById(app);
        return AppVO.from(appMapper.selectById(app.getId()));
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
