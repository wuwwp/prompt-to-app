package com.onetoall.common.api;

import java.util.List;
import java.util.function.Function;

/**
 * 游标分页的唯一实现：调用方按 {@link #clamp(int)} + 1 取数，这里负责裁剪与下一页游标。
 */
public final class CursorPage {

    public static final int MAX_SIZE = 50;

    private CursorPage() {
    }

    public static int clamp(int size) {
        return Math.clamp(size, 1, MAX_SIZE);
    }

    public static <T, R> PageResult<R> of(List<T> fetched, int requestedSize,
                                          Function<T, Long> idOf, Function<T, R> mapper) {
        int limit = clamp(requestedSize);
        boolean hasMore = fetched.size() > limit;
        List<T> rows = hasMore ? fetched.subList(0, limit) : fetched;
        String nextCursor = hasMore
                ? String.valueOf(idOf.apply(rows.get(rows.size() - 1)))
                : null;
        return new PageResult<>(rows.stream().map(mapper).toList(), nextCursor);
    }
}
