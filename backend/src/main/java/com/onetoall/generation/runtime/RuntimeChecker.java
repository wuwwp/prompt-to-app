package com.onetoall.generation.runtime;

import java.util.List;
import java.util.Map;

/**
 * 生成物的运行检查：用浏览器打开临时预览，收集控制台错误与页面异常。
 * routes 是产物声明的路由（静态模式为空），运行检查会逐个打开，覆盖用户真实会走到的页面。
 * 实现不可用时返回 skipped，不阻断生成。
 */
public interface RuntimeChecker {

    RuntimeReport check(Map<String, String> files, List<String> routes);
}
