package com.onetoall.generation.runtime;

import java.util.Map;

/**
 * 生成物的运行检查：用浏览器打开临时预览，收集控制台错误与页面异常。
 * 实现不可用时返回 skipped，不阻断生成。
 */
public interface RuntimeChecker {

    RuntimeReport check(Map<String, String> files);
}
