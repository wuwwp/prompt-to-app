package com.onetoall.generation.vue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 路由契约检查：页面里出现的跳转目标，必须能落到 router 里声明的路由或 name 上。
 * 类型检查与构建都不会发现“跳转到不存在的路由”这类跨文件错误，构建一个能跑的页面很容易，
 * 但用户点进去是白屏。这里只做确定性的对照，不猜测意图：命中与否都能指出具体位置。
 */
public final class RouteContract {

    /** 路由对象里的 path / name 字段；按出现顺序配对成一条路由。 */
    private static final Pattern ROUTE_FIELD = Pattern.compile(
            "\\b(path|name)\\s*:\\s*['\"]([^'\"]+)['\"]");

    /** router.push('/x')、router.replace(`/x/${id}`)、$router.push(...) */
    private static final Pattern PUSH_LITERAL = Pattern.compile(
            "\\$?router\\.(?:push|replace)\\(\\s*(['\"`])([^'\"`]*)\\1");

    /** router.push({ name: 'x' }) */
    private static final Pattern PUSH_NAMED = Pattern.compile(
            "\\$?router\\.(?:push|replace)\\(\\s*\\{[^}]*?\\bname\\s*:\\s*(['\"])([^'\"]+)\\1");

    /** router.push({ path: '/x' })：同样要求落到真实路由 */
    private static final Pattern PUSH_OBJECT_PATH = Pattern.compile(
            "\\$?router\\.(?:push|replace)\\(\\s*\\{[^}]*?\\bpath\\s*:\\s*(['\"])([^'\"]+)\\1");

    /** <router-link to="/x"> */
    private static final Pattern LINK_LITERAL = Pattern.compile(
            "<router-link\\b[^>]*?\\sto\\s*=\\s*\"([^\"]+)\"");

    /** <router-link :to="{ name: 'x' }">；内容再交给命名跳转解析 */
    private static final Pattern LINK_BOUND = Pattern.compile(
            "<router-link\\b[^>]*?:to\\s*=\\s*\"([^\"]+)\"");

    private static final Pattern NAME_IN_OBJECT = Pattern.compile(
            "\\bname\\s*:\\s*(['\"])([^'\"]+)\\1");

    /** 模板字符串里的变量段：/detail/${item.id} 视为 /detail/:param 后再与路由匹配。 */
    private static final Pattern TEMPLATE_PARAM = Pattern.compile("\\$\\{[^}]*}");

    private static final int MAX_REPORTED = 8;

    public record Route(String path, String name) {
    }

    private RouteContract() {
    }

    /**
     * 路由表：只认 { path, name } 平铺写法。相对路径（children 里的子路由）不参与校验，
     * 因为无法可靠推断父路径；提示词已要求路由平铺。
     */
    public static List<Route> routes(Map<String, String> sources) {
        String routerSource = routerSource(sources);
        List<Route> routes = new ArrayList<>();
        if (routerSource == null) {
            return routes;
        }
        String pendingName = null;
        Matcher matcher = ROUTE_FIELD.matcher(routerSource);
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = matcher.group(2);
            if ("name".equals(key)) {
                if (!routes.isEmpty() && routes.get(routes.size() - 1).name() == null) {
                    Route last = routes.remove(routes.size() - 1);
                    routes.add(new Route(last.path(), value));
                } else {
                    pendingName = value;
                }
                continue;
            }
            if (!value.startsWith("/") && !value.isEmpty()) {
                pendingName = null;
                continue;
            }
            routes.add(new Route(value.isEmpty() ? "/" : value, pendingName));
            pendingName = null;
        }
        return routes;
    }

    public static List<String> routePaths(Map<String, String> sources) {
        Set<String> paths = new LinkedHashSet<>();
        for (Route route : routes(sources)) {
            if (!route.path().contains("*")) {
                paths.add(route.path());
            }
        }
        return new ArrayList<>(paths);
    }

    /**
     * 校验所有源码文件里的跳转目标；返回可直接交给模型修的描述。
     */
    public static List<String> check(Map<String, String> sources) {
        if (sources == null || sources.isEmpty()) {
            return List.of();
        }
        List<Route> routes = routes(sources);
        if (routes.isEmpty()) {
            return List.of("src/router/index.ts 里没有解析到任何路由声明，需要按 { path, name } 平铺声明路由");
        }
        List<String> errors = new ArrayList<>();
        Set<String> reported = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            String path = entry.getKey();
            if (!path.endsWith(".vue") && !path.endsWith(".ts")) {
                continue;
            }
            String content = entry.getValue();
            if (content == null || content.isBlank()) {
                continue;
            }
            Matcher push = PUSH_LITERAL.matcher(content);
            while (push.find()) {
                String target = push.group(2);
                if (!target.startsWith("/") || continuesAfter(content, push.end())) {
                    continue;
                }
                reportUnmatchedPath(path, content, push.start(), target, routes, errors, reported);
                if (errors.size() >= MAX_REPORTED) {
                    return errors;
                }
            }
            Matcher named = PUSH_NAMED.matcher(content);
            while (named.find()) {
                reportUnknownName(path, content, named.start(), named.group(2), routes, errors,
                        reported);
                if (errors.size() >= MAX_REPORTED) {
                    return errors;
                }
            }
            Matcher objectPath = PUSH_OBJECT_PATH.matcher(content);
            while (objectPath.find()) {
                String target = objectPath.group(2);
                if (target.startsWith("/") && !continuesAfter(content, objectPath.end())) {
                    reportUnmatchedPath(path, content, objectPath.start(), target, routes, errors,
                            reported);
                    if (errors.size() >= MAX_REPORTED) {
                        return errors;
                    }
                }
            }
            Matcher link = LINK_LITERAL.matcher(content);
            while (link.find()) {
                String target = link.group(1);
                if (!target.startsWith("/") && !target.startsWith("#/")) {
                    continue;
                }
                reportUnmatchedPath(path, content, link.start(),
                        target.startsWith("#") ? target.substring(1) : target,
                        routes, errors, reported);
                if (errors.size() >= MAX_REPORTED) {
                    return errors;
                }
            }
            Matcher bound = LINK_BOUND.matcher(content);
            while (bound.find()) {
                Matcher nameInObject = NAME_IN_OBJECT.matcher(bound.group(1));
                if (nameInObject.find()) {
                    reportUnknownName(path, content, bound.start(), nameInObject.group(2),
                            routes, errors, reported);
                    if (errors.size() >= MAX_REPORTED) {
                        return errors;
                    }
                }
            }
        }
        return errors;
    }

    private static void reportUnmatchedPath(String path, String content, int offset, String target,
                                            List<Route> routes, List<String> errors,
                                            Set<String> reported) {
        String normalized = normalize(target);
        if (normalized == null) {
            return;
        }
        boolean matched = routes.stream().anyMatch(route -> matches(normalized, route.path()));
        if (matched) {
            return;
        }
        String key = path + ":" + normalized;
        if (!reported.add(key)) {
            return;
        }
        errors.add(location(path, content, offset) + " 跳转到 " + target
                + "，但路由表里没有对应的路由（现有路由：" + describePaths(routes)
                + "）。页面之间的跳转必须落到真实路由；优先改用具名跳转 router.push({ name: '...' })。");
    }

    private static void reportUnknownName(String path, String content, int offset, String name,
                                          List<Route> routes, List<String> errors,
                                          Set<String> reported) {
        boolean known = routes.stream().anyMatch(route -> name.equals(route.name()));
        if (known) {
            return;
        }
        String key = path + ":name:" + name;
        if (!reported.add(key)) {
            return;
        }
        errors.add(location(path, content, offset) + " 使用了路由 name \"" + name
                + "\"，但路由表里没有这个 name（现有 name：" + describeNames(routes)
                + "）。name 必须与 src/router/index.ts 里声明的完全一致。");
    }

    /** 去掉查询串和 hash；模板字符串变量段折成 :param；返回 null 表示无法校验。 */
    private static String normalize(String target) {
        String value = target.trim();
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        int hash = value.indexOf('#');
        if (hash > 0) {
            value = value.substring(0, hash);
        }
        value = TEMPLATE_PARAM.matcher(value).replaceAll(":param");
        if (value.isEmpty() || ":param".equals(value)) {
            return null;
        }
        if (!value.startsWith("/")) {
            value = "/" + value;
        }
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static boolean matches(String target, String routePath) {
        String route = routePath.isEmpty() ? "/" : routePath;
        if (route.equals(target)) {
            return true;
        }
        if (route.contains("*")) {
            return false;
        }
        String[] targetParts = target.split("/", -1);
        String[] routeParts = route.split("/", -1);
        if (targetParts.length != routeParts.length) {
            return false;
        }
        for (int i = 0; i < routeParts.length; i++) {
            String segment = routeParts[i];
            if (segment.startsWith(":") || segment.contains("(")) {
                continue;
            }
            if (!segment.equals(targetParts[i])) {
                return false;
            }
        }
        return true;
    }

    /** 字符串后面接 + 表示还在拼接（'/destination/' + id），这种前缀不参与校验 */
    private static boolean continuesAfter(String content, int end) {
        int index = end;
        while (index < content.length() && Character.isWhitespace(content.charAt(index))) {
            index++;
        }
        return index < content.length() && content.charAt(index) == '+';
    }

    private static String location(String path, String content, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                line++;
            }
        }
        return path + ":" + line;
    }

    private static String describePaths(List<Route> routes) {
        StringBuilder text = new StringBuilder();
        for (Route route : routes) {
            if (!text.isEmpty()) {
                text.append('、');
            }
            text.append(route.path());
        }
        return text.toString();
    }

    private static String describeNames(List<Route> routes) {
        StringBuilder text = new StringBuilder();
        Set<String> names = new LinkedHashSet<>();
        for (Route route : routes) {
            if (route.name() != null) {
                names.add(route.name());
            }
        }
        for (String name : names) {
            if (!text.isEmpty()) {
                text.append('、');
            }
            text.append(name);
        }
        return text.isEmpty() ? "无" : text.toString();
    }

    private static String routerSource(Map<String, String> sources) {
        String fallback = null;
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            String path = entry.getKey();
            if (path.endsWith("router/index.ts")) {
                return entry.getValue();
            }
            if (fallback == null && entry.getValue() != null
                    && entry.getValue().contains("createRouter(")) {
                fallback = entry.getValue();
            }
        }
        return fallback;
    }

    /** 供运行检查逐个打开的路径；参数段用 1 占位。 */
    public static List<String> runtimePaths(Map<String, String> sources) {
        Set<String> paths = new LinkedHashSet<>();
        for (String path : routePaths(sources)) {
            String concrete = path.replaceAll(":[^/]+", "1");
            if (concrete.startsWith("/")) {
                paths.add(concrete);
            }
        }
        return new ArrayList<>(paths);
    }
}
