package com.onetoall.generation.preview;

import org.springframework.util.StringUtils;

/**
 * 预览的两种用途：查看（纯净副本）与编辑（注入点选脚本）。
 * 下载与部署始终使用纯净副本。
 */
public enum PreviewMode {

    VIEW,
    EDIT;

    public static PreviewMode of(String query) {
        if (!StringUtils.hasText(query)) {
            return VIEW;
        }
        for (String part : query.split("&")) {
            if ("edit=1".equals(part)) {
                return EDIT;
            }
        }
        return VIEW;
    }
}
