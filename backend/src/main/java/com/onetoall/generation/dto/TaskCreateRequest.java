package com.onetoall.generation.dto;

import jakarta.validation.constraints.Size;

public record TaskCreateRequest(
        String type,
        @Size(max = 300, message = "选择器最多 300 字") String selector,
        @Size(max = 40, message = "标签最多 40 字") String tag,
        @Size(max = 200, message = "元素文字最多 200 字") String text,
        @Size(max = 200, message = "页面路径最多 200 字") String pagePath,
        Long retryMessageId,
        String instruction,
        /** 对话式需求梳理里已经落库的那条用户消息；有它就不再重复写一条。 */
        Long discussionMessageId
) {
}
