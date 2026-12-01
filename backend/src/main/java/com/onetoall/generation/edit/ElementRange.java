package com.onetoall.generation.edit;

import java.util.List;

/**
 * HTML 中带 data-oid 的元素在源码里的区间。端点是字符下标，左闭右开。
 */
public record ElementRange(String oid, String path, String tag, int start, int end,
                           String id, List<String> classes) {

    public String fragment(String content) {
        return content.substring(start, end);
    }
}
