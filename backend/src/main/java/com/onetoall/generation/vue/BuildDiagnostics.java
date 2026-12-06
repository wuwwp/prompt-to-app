package com.onetoall.generation.vue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 vue-tsc / vite / esbuild 的原始日志收敛成少量高信号诊断。
 * 模型只需要“哪个文件、哪一行、什么错误”，重复的级联报错和 node_modules 堆栈只会挤占上下文；
 * 解析不出结构化诊断时才退回原始日志尾部，保证不会因为格式变化而丢掉错误。
 */
public final class BuildDiagnostics {

    /** 一条诊断；line/column 为 0 表示日志里没有给出行号（例如模块解析失败）。 */
    public record Diagnostic(String file, int line, int column, String code, String message,
                             int count) {
    }

    private static final int MAX_DIAGNOSTICS = 20;
    private static final int MAX_RAW_CHARS = 4000;
    private static final String EXTENSIONS = "vue|ts|tsx|mts|cts|js|mjs|jsx|json|css|html";

    /** vue-tsc 默认格式：src/Home.vue:12:5 - error TS2322: Type 'string'... */
    private static final Pattern TSC_PRETTY = Pattern.compile(
            "^(\\S+?\\.(?:" + EXTENSIONS + ")):(\\d+):(\\d+)\\s+-\\s+error\\s+(TS\\d+):\\s*(.+)$");

    /** tsc 默认格式：src/router/index.ts(3,15): error TS2307: Cannot find module... */
    private static final Pattern TSC_DEFAULT = Pattern.compile(
            "^(\\S+?\\.(?:" + EXTENSIONS + "))\\((\\d+),(\\d+)\\):\\s*error\\s+(TS\\d+):\\s*(.+)$");

    /** esbuild：src/App.vue:10:20: ERROR: Expected identifier but found "}" */
    private static final Pattern ESBUILD = Pattern.compile(
            "^(\\S+?\\.(?:" + EXTENSIONS + ")):(\\d+):(\\d+):\\s*ERROR:\\s*(.+)$");

    /** vite：Rollup failed to resolve import "@/views/Home.vue" from "src/router/index.ts". */
    private static final Pattern ROLLUP_RESOLVE = Pattern.compile(
            "^\\[vite\\]:\\s*Rollup failed to resolve import \"([^\"]+)\" from \"([^\"]+)\".*$");

    private static final Pattern ANSI = Pattern.compile("\\u001B\\[[;\\d]*[ -/]*[@-~]");

    private static final Map<String, String> HINTS = Map.ofEntries(
            Map.entry("TS2307", "import 路径必须指向已安装的依赖或 src/ 下真实存在的文件，注意大小写"),
            Map.entry("TS2322", "类型不匹配：按目标类型修改值，或把变量/参数标注成正确的类型"),
            Map.entry("TS2339", "对象上不存在这个属性：检查类型定义与拼写"),
            Map.entry("TS2353", "对象里写了类型不存在的字段：删掉多余字段，或按类型定义补正"),
            Map.entry("TS2345", "参数类型不匹配：检查函数或组件要求的参数类型"),
            Map.entry("TS2551", "属性名可能拼错：对照类型定义修正"),
            Map.entry("TS1005", "语法错误：检查括号、逗号与标签是否配对"),
            Map.entry("TS1109", "表达式缺失：检查模板或对象字面量是否写完整"),
            Map.entry("TS2304", "名称未定义：补上 import 或修正拼写"),
            Map.entry("TS2769", "没有匹配的重载：检查组件 props 与事件参数的类型"),
            Map.entry("TS7016", "缺少类型声明：不要引用没有类型定义的包"),
            Map.entry("TS18048", "值可能为 undefined：先判空再使用"),
            Map.entry("TS2532", "值可能为 undefined：先判空再使用"),
            Map.entry("TS7006", "参数隐式 any：给参数标注类型"),
            Map.entry("VITE_RESOLVE", "模块无法解析：只引用预装依赖或 src/ 下真实存在的文件"));

    private BuildDiagnostics() {
    }

    /** 解析并格式化，直接放进交给模型的修复提示词。 */
    public static List<String> normalize(String log) {
        List<Diagnostic> diagnostics = parse(log);
        if (diagnostics.isEmpty()) {
            String raw = tail(log, MAX_RAW_CHARS);
            return raw.isBlank() ? List.of() : List.of(raw);
        }
        List<String> lines = new ArrayList<>();
        for (Diagnostic diagnostic : diagnostics) {
            lines.add(format(diagnostic));
        }
        return lines;
    }

    /** 按“文件 + 错误码 + 错误文本”去重，同一个根因只保留一条并标出现次数。 */
    public static List<Diagnostic> parse(String log) {
        if (log == null || log.isBlank()) {
            return List.of();
        }
        String text = ANSI.matcher(log).replaceAll("");
        Map<String, Diagnostic> unique = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            Diagnostic diagnostic = parseLine(line.strip());
            if (diagnostic == null || diagnostic.file().contains("node_modules/")) {
                continue;
            }
            String key = diagnostic.file() + "|" + diagnostic.code() + "|"
                    + diagnostic.message();
            Diagnostic existing = unique.get(key);
            if (existing == null) {
                unique.put(key, diagnostic);
            } else {
                unique.put(key, new Diagnostic(existing.file(), existing.line(),
                        existing.column(), existing.code(), existing.message(),
                        existing.count() + 1));
            }
            if (unique.size() >= MAX_DIAGNOSTICS) {
                break;
            }
        }
        return new ArrayList<>(unique.values());
    }

    private static Diagnostic parseLine(String line) {
        if (line.isEmpty()) {
            return null;
        }
        Matcher matcher = TSC_PRETTY.matcher(line);
        if (matcher.matches()) {
            return diagnostic(matcher.group(1), matcher.group(2), matcher.group(3),
                    matcher.group(4), matcher.group(5));
        }
        matcher = TSC_DEFAULT.matcher(line);
        if (matcher.matches()) {
            return diagnostic(matcher.group(1), matcher.group(2), matcher.group(3),
                    matcher.group(4), matcher.group(5));
        }
        matcher = ESBUILD.matcher(line);
        if (matcher.matches()) {
            return diagnostic(matcher.group(1), matcher.group(2), matcher.group(3),
                    "ESBUILD", matcher.group(4));
        }
        matcher = ROLLUP_RESOLVE.matcher(line);
        if (matcher.matches()) {
            return new Diagnostic(matcher.group(2), 0, 0, "VITE_RESOLVE",
                    "无法解析导入 \"" + matcher.group(1) + "\"", 1);
        }
        return null;
    }

    private static Diagnostic diagnostic(String file, String line, String column, String code,
                                         String message) {
        return new Diagnostic(file, parseInt(line), parseInt(column), code, message.strip(), 1);
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String format(Diagnostic diagnostic) {
        StringBuilder text = new StringBuilder(diagnostic.file());
        if (diagnostic.line() > 0) {
            text.append(':').append(diagnostic.line());
            if (diagnostic.column() > 0) {
                text.append(':').append(diagnostic.column());
            }
        }
        text.append(" [").append(diagnostic.code()).append("] ")
                .append(diagnostic.message());
        if (diagnostic.count() > 1) {
            text.append("（同一处错误出现 ").append(diagnostic.count()).append(" 次）");
        }
        String hint = HINTS.get(diagnostic.code());
        if (hint != null) {
            text.append(" 提示：").append(hint);
        }
        return text.toString();
    }

    private static String tail(String text, int max) {
        if (text == null) {
            return "";
        }
        String normalized = ANSI.matcher(text).replaceAll("").strip();
        return normalized.length() <= max
                ? normalized : "…" + normalized.substring(normalized.length() - max);
    }
}
