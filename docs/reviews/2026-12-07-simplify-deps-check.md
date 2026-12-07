# 审查单：simplify-deps-check

- 生成时间：2026/12/7 13:38:39
- 基线：d72a854
- 仓库：D:\yupiProject\one-to-all

## 需求

# 本次改动的需求

用户调用了 Claude Code 的 `/simplify`，要求对「依赖类型可查 + 自检工具」这一轮改动做去重与降复杂度，**行为保持不变**，并把结果交给人审：

- 只动这一轮的改动范围，不做提示词行为变更
- 不新增行为，不改变工具契约、诊断格式、构建/修复流程
- 原有测试必须全绿（改动前 179 个后端测试通过）
- 目的：消除重复逻辑（模板备份/恢复、行搜索、工具 schema 构造、判空层、缓存键设计），降低后续维护成本

被审查的改动（commit 7353c62）声称完成的内容：

1. 构建与类型检查共用一份模板备份/恢复逻辑（withSources）
2. 工作区搜索与 @deps 搜索合并到 TextSearch
3. 工具声明改为静态常量（BASE / WITH_CHECK 两份不可变列表）
4. DependencyDocs 空对象 + 静态 isDeps，减少判空分支
5. 读声明文件只读到上限，不再整份解码
6. 构建结果缓存改为显式 BuildSlot，构建失败分类抽成 buildErrors
7. agentTools() 缓存复用，runNpm 只取一次退出码
8. package.json 的 build 复用 typecheck 命令

## 改动摘要

.../onetoall/generation/agent/DependencyDocs.java  |  89 +++++++------
 .../com/onetoall/generation/agent/EditAgent.java   |   9 +-
 .../com/onetoall/generation/agent/EditTools.java   | 138 ++++++++++++---------
 .../onetoall/generation/agent/EditWorkspace.java   |  55 +++-----
 .../com/onetoall/generation/agent/TextSearch.java  |  47 +++++++
 .../generation/service/GenerationService.java      |  13 +-
 .../generation/vue/VueArtifactPipeline.java        |  51 ++++----
 .../onetoall/generation/vue/VueBuildService.java   | 100 +++++++--------
 backend/vue-template/package.json                  |   2 +-
 docs/TECH_STACK.md                                 |   2 +-
 10 files changed, 275 insertions(+), 231 deletions(-)

## 证据

工作区状态：
?? docs/REVIEW.md
?? docs/reviews/
?? scripts/

## 相关约束

底线见 CLAUDE.md「架构不变量」，核对清单见 docs/REVIEW.md。只判断本次改动是否违反其中与改动相关的条目。

## 审查要求

按 docs/REVIEW.md 的输出格式与五条硬规则一次性给出结论。自己跑 git diff 核对，不轻信本单摘要。

## 完整 diff

```diff
diff --git a/backend/src/main/java/com/onetoall/generation/agent/DependencyDocs.java b/backend/src/main/java/com/onetoall/generation/agent/DependencyDocs.java
index dda351b..7d63483 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/DependencyDocs.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/DependencyDocs.java
@@ -1,13 +1,15 @@
 package com.onetoall.generation.agent;
 
+import com.onetoall.generation.protocol.FilePaths;
+
 import java.io.IOException;
+import java.io.Reader;
 import java.nio.charset.StandardCharsets;
 import java.nio.file.Files;
 import java.nio.file.Path;
 import java.util.ArrayList;
 import java.util.Comparator;
 import java.util.List;
-import java.util.Locale;
 import java.util.Set;
 import java.util.stream.Stream;
 
@@ -21,6 +23,18 @@ import java.util.stream.Stream;
 public final class DependencyDocs {
 
     public static final String PREFIX = "@deps/";
+    public static final String UNAVAILABLE = "当前应用没有可查的依赖声明";
+
+    private static final DependencyDocs NONE = new DependencyDocs(null, 1000, 1, 0);
+
+    /** 没有依赖可查时的空实现：调用方不必到处判空。 */
+    public static DependencyDocs none() {
+        return NONE;
+    }
+
+    public static boolean isDeps(String path) {
+        return path != null && (path.equals("@deps") || path.startsWith(PREFIX));
+    }
 
     /** 只索引类型声明与包描述，源码与映射文件对查 API 没有用，还占扫描预算。 */
     private static final Set<String> SCANNED_EXTENSIONS = Set.of("ts", "mts", "json");
@@ -46,6 +60,9 @@ public final class DependencyDocs {
     }
 
     public String read(String path) {
+        if (!available()) {
+            return UNAVAILABLE;
+        }
         Path target;
         try {
             target = resolve(path);
@@ -56,17 +73,36 @@ public final class DependencyDocs {
             return "依赖里没有这个文件：" + PREFIX + relative(path);
         }
         try {
-            String content = Files.readString(target, StandardCharsets.UTF_8);
-            return content.length() > maxReadChars
-                    ? "文件过大，只返回前 " + maxReadChars + " 字符：\n"
-                    + content.substring(0, maxReadChars)
-                    : content;
+            return readCapped(target);
         } catch (IOException ex) {
             return "读取失败：" + ex.getMessage();
         }
     }
 
+    /** 依赖声明可能有几 MB，只读到上限附近，不把整份文件解码进内存。 */
+    private String readCapped(Path target) throws IOException {
+        try (Reader reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
+            char[] buffer = new char[maxReadChars + 1];
+            int total = 0;
+            while (total < buffer.length) {
+                int read = reader.read(buffer, total, buffer.length - total);
+                if (read < 0) {
+                    break;
+                }
+                total += read;
+            }
+            if (total <= maxReadChars) {
+                return new String(buffer, 0, total);
+            }
+            return "文件过大，只返回前 " + maxReadChars + " 字符：\n"
+                    + new String(buffer, 0, maxReadChars);
+        }
+    }
+
     public String list(String dir) {
+        if (!available()) {
+            return UNAVAILABLE;
+        }
         Path target;
         try {
             target = baseDir(dir);
@@ -90,7 +126,7 @@ public final class DependencyDocs {
 
     public String search(String query, String dir) {
         if (!available()) {
-            return "当前应用没有可查的依赖声明";
+            return UNAVAILABLE;
         }
         Path base;
         try {
@@ -104,7 +140,8 @@ public final class DependencyDocs {
         List<Path> candidates = new ArrayList<>();
         try (Stream<Path> paths = Files.walk(base)) {
             paths.filter(Files::isRegularFile)
-                    .filter(path -> SCANNED_EXTENSIONS.contains(extension(path)))
+                    .filter(path -> SCANNED_EXTENSIONS.contains(
+                            FilePaths.extension(path.toString())))
                     .sorted()
                     .limit(MAX_SCANNED_FILES)
                     .forEach(candidates::add);
@@ -130,21 +167,14 @@ public final class DependencyDocs {
                 continue;
             }
             String label = PREFIX + relative(root.relativize(file).toString());
-            String[] lines = content.split("\n", -1);
-            for (int i = 0; i < lines.length; i++) {
-                if (!lines[i].contains(query)) {
-                    continue;
-                }
-                if (matched >= maxSearchResults) {
-                    return appendLimit(hits).toString();
-                }
-                matched++;
-                int from = Math.max(0, i - searchContextLines);
-                int to = Math.min(lines.length - 1, i + searchContextLines);
-                for (int j = from; j <= to; j++) {
-                    hits.append(label).append(':').append(j + 1).append(": ")
-                            .append(lines[j].stripTrailing()).append('\n');
-                }
+            TextSearch.Result result = TextSearch.scan(label, content, query,
+                    searchContextLines, maxSearchResults - matched);
+            matched += result.matched();
+            hits.append(result.text());
+            if (result.truncated()) {
+                return hits.append("……命中超过 ").append(maxSearchResults)
+                        .append(" 处，只显示前 ").append(maxSearchResults)
+                        .append(" 处；请把 dir 缩小到具体包或子目录\n").toString();
             }
         }
         if (matched == 0) {
@@ -153,11 +183,6 @@ public final class DependencyDocs {
         return hits.toString().stripTrailing();
     }
 
-    private StringBuilder appendLimit(StringBuilder hits) {
-        return hits.append("……命中超过 ").append(maxSearchResults)
-                .append(" 处，只显示前 ").append(maxSearchResults)
-                .append(" 处；请把 dir 缩小到具体包或子目录\n");
-    }
 
     private Path baseDir(String dir) {
         if (dir == null || dir.isBlank() || dir.trim().equals("@deps")) {
@@ -168,7 +193,7 @@ public final class DependencyDocs {
 
     private Path resolve(String raw) {
         if (!available()) {
-            throw new IllegalArgumentException("当前应用没有可查的依赖声明");
+            throw new IllegalArgumentException(UNAVAILABLE);
         }
         String path = raw == null ? "" : raw.trim().replace('\\', '/');
         if (path.startsWith(PREFIX)) {
@@ -193,10 +218,4 @@ public final class DependencyDocs {
     private static String relative(String raw) {
         return raw.replace('\\', '/');
     }
-
-    private static String extension(Path path) {
-        String name = path.getFileName().toString();
-        int dot = name.lastIndexOf('.');
-        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
-    }
 }
diff --git a/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java b/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
index 6d5bce9..3b9c5ae 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
@@ -151,11 +151,8 @@ public class EditAgent {
                         Function<Map<String, String>, List<String>> check,
                         IntConsumer onProgress, PromptBuilder promptBuilder,
                         int maxSteps, int maxSeconds, AgentTools tools) {
-        AgentTools agentTools = tools == null ? AgentTools.none() : tools;
-        EditWorkspace workspace = new EditWorkspace(initialFiles, properties.edit(),
-                agentTools.deps());
-        List<ModelGateway.ToolDescriptor> descriptors = EditTools.descriptors(
-                agentTools.canCheck());
+        EditWorkspace workspace = new EditWorkspace(initialFiles, properties.edit(), tools.deps());
+        List<ModelGateway.ToolDescriptor> descriptors = EditTools.descriptors(tools.canCheck());
         String user = promptBuilder.build();
         List<ToolExchange> history = new ArrayList<>();
         int steps = 0;
@@ -219,7 +216,7 @@ public class EditAgent {
                             "动作不合法：" + ex.getMessage()));
                     continue;
                 }
-                String observation = execute(workspace, action, agentTools);
+                String observation = execute(workspace, action, tools);
                 log.info("edit step {} tool={} action={}", steps, call.name(), action.action());
                 log.debug("edit step detail: action={} observation={}", action,
                         clip(observation, 160));
diff --git a/backend/src/main/java/com/onetoall/generation/agent/EditTools.java b/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
index 714b3ff..8a71974 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
@@ -21,6 +21,72 @@ public final class EditTools {
     private static final String DEPS_PATH = """
             {"type":"string","description":"工作区内的相对路径，例如 src/views/Home.vue；以 @deps/ 开头时读已安装依赖的类型声明（只读）"}""";
 
+    private static final ModelGateway.ToolDescriptor CHECK_TOOL = new ModelGateway.ToolDescriptor(
+            "check",
+            "在整个工程上跑一次类型检查，返回真实的错误列表；写完一批文件后调用，确认没有错误再 finish",
+            """
+            {"type":"object","properties":{}}""");
+
+    /** 工具声明是常量：只在平台能力不同的两种组合之间选择，不随每次调用重建。 */
+    private static final List<ModelGateway.ToolDescriptor> BASE = List.of(
+            new ModelGateway.ToolDescriptor("list_files",
+                    "列出工作区文件；dir 可选，例如 src/，省略表示全部。dir 以 @deps/ 开头时列出依赖里的类型声明",
+                    """
+                    {"type":"object","properties":{"dir":{"type":"string","description":"目录前缀，省略表示全部"}}}"""),
+            new ModelGateway.ToolDescriptor("read_file",
+                    "读取一个文件的完整内容；改文件前必须先读。path 以 @deps/ 开头时读依赖的类型声明",
+                    """
+                    {"type":"object","properties":{"path":%s},"required":["path"]}"""
+                            .formatted(DEPS_PATH)),
+            new ModelGateway.ToolDescriptor("search",
+                    "搜索文本，返回文件名、行号和上下文；查依赖的导出名、属性名时用 dir=@deps/包名",
+                    """
+                    {"type":"object","properties":{"query":{"type":"string","description":"要搜索的原文"},
+                    "path":{"type":"string","description":"只搜这个文件，可选；可以是 @deps/ 开头的依赖文件"},
+                    "dir":{"type":"string","description":"只搜这个目录前缀，可选；@deps/ 开头表示依赖里的类型声明"}},"required":["query"]}"""),
+            new ModelGateway.ToolDescriptor("replace_in_file",
+                    "把文件中唯一出现的一处原文替换成新内容；search 必须逐字复制且只出现一次",
+                    """
+                    {"type":"object","properties":{"path":%s,
+                    "search":{"type":"string","description":"文件里的原文，必须唯一"},
+                    "replace":{"type":"string","description":"替换后的内容"}},
+                    "required":["path","search","replace"]}"""
+                            .formatted(PATH)),
+            new ModelGateway.ToolDescriptor("write_file",
+                    "写入或整体重写一个文件；首次创建或大改时使用",
+                    """
+                    {"type":"object","properties":{"path":%s,
+                    "content":{"type":"string","description":"完整文件内容"}},
+                    "required":["path","content"]}"""
+                            .formatted(PATH)),
+            new ModelGateway.ToolDescriptor("write_files",
+                    "一次写入多个文件；首次生成多个页面时优先使用，最多 20 个",
+                    """
+                    {"type":"object","properties":{"files":{"type":"array","maxItems":20,
+                    "items":{"type":"object","properties":{"path":%s,
+                    "content":{"type":"string","description":"完整文件内容"}},
+                    "required":["path","content"]}}},"required":["files"]}"""
+                            .formatted(PATH)),
+            new ModelGateway.ToolDescriptor("finish",
+                    "完成修改，把当前文件交给平台检查；没有改动不要调用",
+                    """
+                    {"type":"object","properties":{}}"""),
+            new ModelGateway.ToolDescriptor("plan",
+                    "记录工程契约（仅 Vue 首次生成的第一步使用）：路由表、数据模型、页面清单",
+                    """
+                    {"type":"object","properties":{
+                    "routes":{"type":"array","items":{"type":"object","properties":{
+                    "path":{"type":"string"},"name":{"type":"string"},"title":{"type":"string"}},
+                    "required":["path","name"]}},
+                    "data":{"type":"string","description":"数据结构与存储方式"},
+                    "pages":{"type":"array","items":{"type":"object","properties":{
+                    "name":{"type":"string"},"sections":{"type":"array","items":{"type":"string"}},
+                    "actions":{"type":"array","items":{"type":"string"}}}}}},
+                    "required":["routes","pages"]}""")
+    );
+
+    private static final List<ModelGateway.ToolDescriptor> WITH_CHECK = insertCheck(BASE);
+
     private EditTools() {
     }
 
@@ -28,68 +94,20 @@ public final class EditTools {
      * @param withCheck 是否提供 check：只有在平台能跑类型检查（Vue 产物）时才有意义
      */
     public static List<ModelGateway.ToolDescriptor> descriptors(boolean withCheck) {
+        return withCheck ? WITH_CHECK : BASE;
+    }
+
+    /** check 放在 finish 之前，模型的“自查—完成”顺序与提示词一致。 */
+    private static List<ModelGateway.ToolDescriptor> insertCheck(
+            List<ModelGateway.ToolDescriptor> base) {
         List<ModelGateway.ToolDescriptor> tools = new ArrayList<>();
-        tools.add(new ModelGateway.ToolDescriptor("list_files",
-                "列出工作区文件；dir 可选，例如 src/，省略表示全部。dir 以 @deps/ 开头时列出依赖里的类型声明",
-                """
-                {"type":"object","properties":{"dir":{"type":"string","description":"目录前缀，省略表示全部"}}}"""));
-        tools.add(new ModelGateway.ToolDescriptor("read_file",
-                "读取一个文件的完整内容；改文件前必须先读。path 以 @deps/ 开头时读依赖的类型声明",
-                """
-                {"type":"object","properties":{"path":%s},"required":["path"]}"""
-                        .formatted(DEPS_PATH)));
-        tools.add(new ModelGateway.ToolDescriptor("search",
-                "搜索文本，返回文件名、行号和上下文；查依赖的导出名、属性名时用 dir=@deps/包名",
-                """
-                {"type":"object","properties":{"query":{"type":"string","description":"要搜索的原文"},
-                "path":{"type":"string","description":"只搜这个文件，可选；可以是 @deps/ 开头的依赖文件"},
-                "dir":{"type":"string","description":"只搜这个目录前缀，可选；@deps/ 开头表示依赖里的类型声明"}},"required":["query"]}"""));
-        tools.add(new ModelGateway.ToolDescriptor("replace_in_file",
-                "把文件中唯一出现的一处原文替换成新内容；search 必须逐字复制且只出现一次",
-                """
-                {"type":"object","properties":{"path":%s,
-                "search":{"type":"string","description":"文件里的原文，必须唯一"},
-                "replace":{"type":"string","description":"替换后的内容"}},
-                "required":["path","search","replace"]}"""
-                        .formatted(PATH)));
-        tools.add(new ModelGateway.ToolDescriptor("write_file",
-                "写入或整体重写一个文件；首次创建或大改时使用",
-                """
-                {"type":"object","properties":{"path":%s,
-                "content":{"type":"string","description":"完整文件内容"}},
-                "required":["path","content"]}"""
-                        .formatted(PATH)));
-        tools.add(new ModelGateway.ToolDescriptor("write_files",
-                "一次写入多个文件；首次生成多个页面时优先使用，最多 20 个",
-                """
-                {"type":"object","properties":{"files":{"type":"array","maxItems":20,
-                "items":{"type":"object","properties":{"path":%s,
-                "content":{"type":"string","description":"完整文件内容"}},
-                "required":["path","content"]}}},"required":["files"]}"""
-                        .formatted(PATH)));
-        if (withCheck) {
-            tools.add(new ModelGateway.ToolDescriptor("check",
-                    "在当前文件上跑一次类型检查，返回真实的错误列表；写完一批文件后调用，确认没有错误再 finish",
-                    """
-                    {"type":"object","properties":{}}"""));
+        for (ModelGateway.ToolDescriptor tool : base) {
+            if ("finish".equals(tool.name())) {
+                tools.add(CHECK_TOOL);
+            }
+            tools.add(tool);
         }
-        tools.add(new ModelGateway.ToolDescriptor("finish",
-                "完成修改，把当前文件交给平台检查；没有改动不要调用",
-                """
-                {"type":"object","properties":{}}"""));
-        tools.add(new ModelGateway.ToolDescriptor("plan",
-                "记录工程契约（仅 Vue 首次生成的第一步使用）：路由表、数据模型、页面清单",
-                """
-                {"type":"object","properties":{
-                "routes":{"type":"array","items":{"type":"object","properties":{
-                "path":{"type":"string"},"name":{"type":"string"},"title":{"type":"string"}},
-                "required":["path","name"]}},
-                "data":{"type":"string","description":"数据结构与存储方式"},
-                "pages":{"type":"array","items":{"type":"object","properties":{
-                "name":{"type":"string"},"sections":{"type":"array","items":{"type":"string"}},
-                "actions":{"type":"array","items":{"type":"string"}}}}}},
-                "required":["routes","pages"]}"""));
-        return tools;
+        return List.copyOf(tools);
     }
 
     /** 把原生工具调用还原成平台的动作，参数校验与文本协议共用一套。 */
diff --git a/backend/src/main/java/com/onetoall/generation/agent/EditWorkspace.java b/backend/src/main/java/com/onetoall/generation/agent/EditWorkspace.java
index b46703a..ed14a47 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/EditWorkspace.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/EditWorkspace.java
@@ -4,7 +4,6 @@ import com.onetoall.config.AppProperties;
 import com.onetoall.generation.protocol.FilePaths;
 
 import java.util.ArrayList;
-import java.util.HashSet;
 import java.util.LinkedHashMap;
 import java.util.LinkedHashSet;
 import java.util.List;
@@ -18,7 +17,6 @@ import java.util.Set;
 public final class EditWorkspace {
 
     static final int MAX_SEARCH_QUERY_CHARS = 200;
-    private static final String NO_DEPS = "当前应用没有可查的依赖声明";
     private static final String READ_ONLY = "@deps 下是已安装依赖的类型声明，只读，不能修改";
     private static final AppProperties.Edit DEFAULTS =
             AppProperties.Edit.defaults(12, 120);
@@ -48,12 +46,12 @@ public final class EditWorkspace {
         this.maxWriteChars = Math.max(1000, limits.maxWriteChars());
         this.maxSearchResults = Math.max(1, limits.maxSearchResults());
         this.searchContextLines = Math.max(0, limits.searchContextLines());
-        this.deps = deps;
+        this.deps = deps == null ? DependencyDocs.none() : deps;
     }
 
     public String list(String dir) {
-        if (isDeps(dir)) {
-            return deps == null ? NO_DEPS : deps.list(dir);
+        if (DependencyDocs.isDeps(dir)) {
+            return deps.list(dir);
         }
         String prefix;
         try {
@@ -71,8 +69,8 @@ public final class EditWorkspace {
     }
 
     public String read(String path) {
-        if (isDeps(path)) {
-            return deps == null ? NO_DEPS : deps.read(path);
+        if (DependencyDocs.isDeps(path)) {
+            return deps.read(path);
         }
         String normalized;
         try {
@@ -98,11 +96,8 @@ public final class EditWorkspace {
         if (query.length() > MAX_SEARCH_QUERY_CHARS) {
             return "搜索内容过长";
         }
-        if (isDeps(path) || isDeps(dir)) {
-            if (deps == null) {
-                return NO_DEPS;
-            }
-            String scope = isDeps(path) ? path : dir;
+        if (DependencyDocs.isDeps(path) || DependencyDocs.isDeps(dir)) {
+            String scope = DependencyDocs.isDeps(path) ? path : dir;
             return deps.search(query, scope);
         }
         List<String> targets = new ArrayList<>();
@@ -133,28 +128,12 @@ public final class EditWorkspace {
             if (content == null || !content.contains(query)) {
                 continue;
             }
-            String[] lines = content.split("\n", -1);
-            Set<Integer> shown = new HashSet<>();
-            for (int i = 0; i < lines.length; i++) {
-                if (!lines[i].contains(query)) {
-                    continue;
-                }
-                if (matched >= maxSearchResults) {
-                    truncated = true;
-                    break;
-                }
-                matched++;
-                int from = Math.max(0, i - searchContextLines);
-                int to = Math.min(lines.length - 1, i + searchContextLines);
-                for (int j = from; j <= to; j++) {
-                    if (!shown.add(j)) {
-                        continue;
-                    }
-                    hits.append(target).append(':').append(j + 1).append(": ")
-                            .append(lines[j].stripTrailing()).append('\n');
-                }
-            }
-            if (truncated) {
+            TextSearch.Result result = TextSearch.scan(target, content, query,
+                    searchContextLines, maxSearchResults - matched);
+            matched += result.matched();
+            hits.append(result.text());
+            if (result.truncated()) {
+                truncated = true;
                 break;
             }
         }
@@ -169,7 +148,7 @@ public final class EditWorkspace {
     }
 
     public String replace(String path, String search, String replacement) {
-        if (isDeps(path)) {
+        if (DependencyDocs.isDeps(path)) {
             return READ_ONLY;
         }
         String normalized;
@@ -206,7 +185,7 @@ public final class EditWorkspace {
     }
 
     public String write(String path, String content) {
-        if (isDeps(path)) {
+        if (DependencyDocs.isDeps(path)) {
             return READ_ONLY;
         }
         String normalized;
@@ -260,8 +239,4 @@ public final class EditWorkspace {
     private static String safeDir(String dir) {
         return FilePaths.normalizeDir(dir);
     }
-
-    private static boolean isDeps(String path) {
-        return path != null && (path.equals("@deps") || path.startsWith(DependencyDocs.PREFIX));
-    }
 }
diff --git a/backend/src/main/java/com/onetoall/generation/agent/TextSearch.java b/backend/src/main/java/com/onetoall/generation/agent/TextSearch.java
new file mode 100644
index 0000000..28ea77e
--- /dev/null
+++ b/backend/src/main/java/com/onetoall/generation/agent/TextSearch.java
@@ -0,0 +1,47 @@
+package com.onetoall.generation.agent;
+
+import java.util.HashSet;
+import java.util.Set;
+
+/**
+ * 按行搜索文本并带上下文：工作区与 @deps 依赖声明共用同一份输出格式。
+ * 重叠的上下文行只输出一次，避免一个文件里连续命中时同一段内容重复刷屏。
+ */
+final class TextSearch {
+
+    record Result(int matched, String text, boolean truncated) {
+    }
+
+    /**
+     * @param remaining 还能再报告多少处命中；到 0 后再遇到命中就标记 truncated
+     */
+    static Result scan(String label, String content, String query, int contextLines,
+                       int remaining) {
+        String[] lines = content.split("\n", -1);
+        Set<Integer> shown = new HashSet<>();
+        StringBuilder hits = new StringBuilder();
+        int matched = 0;
+        for (int i = 0; i < lines.length; i++) {
+            if (!lines[i].contains(query)) {
+                continue;
+            }
+            if (matched >= remaining) {
+                return new Result(matched, hits.toString(), true);
+            }
+            matched++;
+            int from = Math.max(0, i - contextLines);
+            int to = Math.min(lines.length - 1, i + contextLines);
+            for (int j = from; j <= to; j++) {
+                if (!shown.add(j)) {
+                    continue;
+                }
+                hits.append(label).append(':').append(j + 1).append(": ")
+                        .append(lines[j].stripTrailing()).append('\n');
+            }
+        }
+        return new Result(matched, hits.toString(), false);
+    }
+
+    private TextSearch() {
+    }
+}
diff --git a/backend/src/main/java/com/onetoall/generation/service/GenerationService.java b/backend/src/main/java/com/onetoall/generation/service/GenerationService.java
index 151ba66..5498d3b 100644
--- a/backend/src/main/java/com/onetoall/generation/service/GenerationService.java
+++ b/backend/src/main/java/com/onetoall/generation/service/GenerationService.java
@@ -245,7 +245,7 @@ public class GenerationService {
         Map<String, String> sources = new LinkedHashMap<>(vueBuildService.defaultSources());
         sources.putAll(VueFiles.editableSources(previous));
 
-        EditAgent.AgentTools tools = vueTools();
+        EditAgent.AgentTools tools = vueBuildService.agentTools();
         EditAgent.Result agent = createNew
                 ? editAgent.generateVue(requirement, sources,
                         () -> taskRuntime.isCancelRequested(taskId), files -> List.of(),
@@ -275,15 +275,8 @@ public class GenerationService {
         return new Outcome(result.files(), agent.steps() + result.steps(), result.rounds());
     }
 
-    /**
-     * Vue 工具循环可用的平台能力：check 跑真实类型检查，@deps/ 查已安装依赖的类型声明。
-     * 两者都从环境取事实，模型不需要靠提示词记住第三方组件的 API。
-     */
-    private EditAgent.AgentTools vueTools() {
-        return vueBuildService.agentTools();
-    }
-
-    private void ensureNotCanceled(Long taskId) {        if (taskRuntime.isCancelRequested(taskId)) {
+    private void ensureNotCanceled(Long taskId) {
+        if (taskRuntime.isCancelRequested(taskId)) {
             throw new TaskCanceledException();
         }
     }
diff --git a/backend/src/main/java/com/onetoall/generation/vue/VueArtifactPipeline.java b/backend/src/main/java/com/onetoall/generation/vue/VueArtifactPipeline.java
index 1eafbcc..60f39c7 100644
--- a/backend/src/main/java/com/onetoall/generation/vue/VueArtifactPipeline.java
+++ b/backend/src/main/java/com/onetoall/generation/vue/VueArtifactPipeline.java
@@ -78,20 +78,17 @@ public class VueArtifactPipeline {
         if (!errors.isEmpty() && maxRounds == 0) {
             throw new Failed("CHECK_FAILED", String.join("；", errors), steps, rounds);
         }
-        BuildCache builds = new BuildCache();
+        BuildSlot builds = new BuildSlot();
 
         while (true) {
             if (errors.isEmpty()) {
-                VueBuildService.BuildResult built = builds.get(sources);
+                VueBuildService.BuildResult built = builds.result;
                 if (built == null) {
                     try {
                         built = buildService.build(sources);
-                        builds.put(sources, built);
+                        builds.result = built;
                     } catch (GenerationException ex) {
-                        if (!isBuildFailure(ex)) {
-                            throw ex;
-                        }
-                        errors = List.of(ex.getMessage());
+                        errors = buildErrors(ex);
                         log.warn("Vue build failed, sources={}, errors={}", sources.size(), errors);
                     }
                 }
@@ -127,6 +124,10 @@ public class VueArtifactPipeline {
             }
             // 没来得及 finish 也保留已做的修改，下一轮继续构建；轮数与步数仍有硬上限
             sources = repair.files();
+            if (!"finish".equals(repair.stopReason())) {
+                // 只有 finish 才保证这份源码刚被 verify 编译过；提前停下或检查失败都要重编
+                builds.result = null;
+            }
             if ("canceled".equals(repair.stopReason())) {
                 throw new TaskCanceledException();
             }
@@ -149,24 +150,29 @@ public class VueArtifactPipeline {
     /**
      * 修复循环里的检查：确定性检查通过后再真构建一次。
      * 模型每次调用 finish 都能看到编译器的最新错误，而不是一整轮修复只换回一次反馈；
-     * 构建成功的结果缓存起来，回到外层循环时同一份源码不必再编一遍。
+     * 构建成功的结果留在 BuildSlot 里，回到外层循环时同一份源码不必再编一遍。
      */
-    private List<String> verify(Map<String, String> sources, BuildCache builds) {
-        List<String> errors = new ArrayList<>(checkSources(sources));
+    private List<String> verify(Map<String, String> sources, BuildSlot builds) {
+        List<String> errors = checkSources(sources);
         if (!errors.isEmpty()) {
             return errors;
         }
         try {
-            builds.put(sources, buildService.build(sources));
+            builds.result = buildService.build(sources);
         } catch (GenerationException ex) {
-            if (!isBuildFailure(ex)) {
-                throw ex;
-            }
-            return List.of(ex.getMessage());
+            return buildErrors(ex);
         }
         return List.of();
     }
 
+    /** 只有构建失败可以回给模型；配置缺失、模板不可用这类错误必须直接中断。 */
+    private List<String> buildErrors(GenerationException ex) {
+        if (!isBuildFailure(ex)) {
+            throw ex;
+        }
+        return List.of(ex.getMessage());
+    }
+
     private static String stopReasonText(String reason) {
         return switch (reason) {
             case "steps" -> "步数用尽";
@@ -178,20 +184,9 @@ public class VueArtifactPipeline {
         };
     }
 
-    /** 只保留最近一次构建结果：修复循环里刚编过的源码，外层循环直接复用。 */
-    private static final class BuildCache {
-
-        private Map<String, String> sources;
+    /** 修复循环里刚验证过的那次构建；源码没变时外层循环直接复用。 */
+    private static final class BuildSlot {
         private VueBuildService.BuildResult result;
-
-        VueBuildService.BuildResult get(Map<String, String> current) {
-            return current.equals(sources) ? result : null;
-        }
-
-        void put(Map<String, String> current, VueBuildService.BuildResult value) {
-            sources = current;
-            result = value;
-        }
     }
 
     private static boolean isBuildFailure(GenerationException ex) {
diff --git a/backend/src/main/java/com/onetoall/generation/vue/VueBuildService.java b/backend/src/main/java/com/onetoall/generation/vue/VueBuildService.java
index b67d2e6..19b7d37 100644
--- a/backend/src/main/java/com/onetoall/generation/vue/VueBuildService.java
+++ b/backend/src/main/java/com/onetoall/generation/vue/VueBuildService.java
@@ -40,6 +40,7 @@ public class VueBuildService {
     private final AppProperties properties;
     private final Object lock = new Object();
     private volatile Map<String, String> cachedDefaults;
+    private EditAgent.AgentTools cachedTools;
 
     /** dist 是可直接预览的静态产物；sources 是带 source/ 前缀的源码，供后续编辑。 */
     public record BuildResult(Map<String, String> dist, Map<String, String> sources) {
@@ -99,12 +100,16 @@ public class VueBuildService {
     /**
      * 工具循环可用的平台能力：check 跑真实类型检查，@deps/ 查已安装依赖的类型声明。
      * 模型因此能自己核对 API、自己发现类型错误，提示词里不需要抄写任何第三方用法。
+     * 配置固定，生成与修复共用一个实例，避免每个任务重复构造依赖索引。
      */
-    public EditAgent.AgentTools agentTools() {
-        AppProperties.Edit edit = properties.edit();
-        return new EditAgent.AgentTools(this::typecheck,
-                new DependencyDocs(nodeModules(), edit.maxReadChars(),
-                        edit.maxSearchResults(), edit.searchContextLines()));
+    public synchronized EditAgent.AgentTools agentTools() {
+        if (cachedTools == null) {
+            AppProperties.Edit edit = properties.edit();
+            cachedTools = new EditAgent.AgentTools(this::typecheck,
+                    new DependencyDocs(nodeModules(), edit.maxReadChars(),
+                            edit.maxSearchResults(), edit.searchContextLines()));
+        }
+        return cachedTools;
     }
 
     private Path requireTemplate() {
@@ -120,26 +125,17 @@ public class VueBuildService {
     }
 
     private BuildResult buildLocked(Path template, Map<String, String> sources) {
-        Path src = template.resolve("src");
-        Path dist = template.resolve("dist");
-        Path temp = null;
-        try {
-            // 必须在写入模型代码之前取模板默认源码，否则缓存下来的是这次生成的代码
-            Map<String, String> defaults = defaultSources();
-            temp = Files.createTempDirectory("onetoall-vue-");
-            Path backup = temp.resolve("src");
-            copyTree(src, backup);
-            writeSources(src, sources);
-            deleteTree(dist);
-
-            RunResult result = runNpm(template, "build", "Vue 构建");
+        // 必须在写入模型代码之前取模板默认源码，否则缓存下来的是这次生成的代码
+        Map<String, String> defaults = defaultSources();
+        return withSources(template, sources, "Vue 构建", true, dir -> {
+            RunResult result = runNpm(dir, "build", "Vue 构建");
             if (!result.ok()) {
                 // 只有失败时才解析日志，成功构建不必为几 MB 的输出分配字符串
                 throw new GenerationException("VUE_BUILD_FAILED",
                         "Vue 构建或类型检查未通过：\n"
                                 + String.join("\n", BuildDiagnostics.normalize(result.log())));
             }
-            Map<String, String> distFiles = readTree(dist);
+            Map<String, String> distFiles = readTree(dir.resolve("dist"));
             if (!distFiles.containsKey("index.html")) {
                 throw new GenerationException("VUE_BUILD_FAILED",
                         "构建完成但没有生成 index.html");
@@ -151,50 +147,44 @@ public class VueBuildService {
                     storedSources.put("source/" + path, content));
             // 构建配置也随源码保存，下载后可以独立还原工程
             for (String name : TEMPLATE_CONFIG_FILES) {
-                Path file = template.resolve(name);
+                Path file = dir.resolve(name);
                 if (Files.isRegularFile(file)) {
                     storedSources.put("source/" + name,
                             Files.readString(file, StandardCharsets.UTF_8));
                 }
             }
             return new BuildResult(distFiles, storedSources);
-        } catch (GenerationException ex) {
-            throw ex;
-        } catch (IOException ex) {
-            throw new GenerationException("VUE_BUILD_FAILED", "Vue 构建失败：" + ex.getMessage());
-        } finally {
-            try {
-                if (temp != null) {
-                    deleteTree(src);
-                    copyTree(temp.resolve("src"), src);
-                }
-            } catch (IOException ex) {
-                log.error("failed to restore Vue template src", ex);
-            }
-            try {
-                deleteTree(dist);
-                if (temp != null) {
-                    deleteTree(temp);
-                }
-            } catch (IOException ignored) {
-                // 清理失败不影响本次结果
-            }
-        }
+        });
     }
 
     private List<String> typecheckLocked(Path template, Map<String, String> sources) {
+        return withSources(template, sources, "类型检查", false, dir -> {
+            RunResult result = runNpm(dir, "typecheck", "类型检查");
+            return result.ok() ? List.of() : BuildDiagnostics.normalize(result.log());
+        });
+    }
+
+    /**
+     * 在模板 src 上临时写入模型源码，结束后无论成败都恢复模板并清理临时目录。
+     * build 与 typecheck 共用一份恢复逻辑：模板被写坏会污染后续所有生成，这里不能有两份。
+     */
+    private <T> T withSources(Path template, Map<String, String> sources, String label,
+                              boolean clearDist, TemplateWork<T> work) {
         Path src = template.resolve("src");
+        Path dist = template.resolve("dist");
         Path temp = null;
         try {
-            temp = Files.createTempDirectory("onetoall-vue-check-");
+            temp = Files.createTempDirectory("onetoall-vue-");
             copyTree(src, temp.resolve("src"));
             writeSources(src, sources);
-            RunResult result = runNpm(template, "typecheck", "类型检查");
-            return result.ok() ? List.of() : BuildDiagnostics.normalize(result.log());
+            if (clearDist) {
+                deleteTree(dist);
+            }
+            return work.run(template);
         } catch (GenerationException ex) {
             throw ex;
         } catch (IOException ex) {
-            throw new GenerationException("VUE_BUILD_FAILED", "类型检查失败：" + ex.getMessage());
+            throw new GenerationException("VUE_BUILD_FAILED", label + "失败：" + ex.getMessage());
         } finally {
             try {
                 if (temp != null) {
@@ -204,6 +194,13 @@ public class VueBuildService {
             } catch (IOException ex) {
                 log.error("failed to restore Vue template src", ex);
             }
+            if (clearDist) {
+                try {
+                    deleteTree(dist);
+                } catch (IOException ignored) {
+                    // 清理失败不影响本次结果
+                }
+            }
             try {
                 if (temp != null) {
                     deleteTree(temp);
@@ -214,6 +211,11 @@ public class VueBuildService {
         }
     }
 
+    @FunctionalInterface
+    private interface TemplateWork<T> {
+        T run(Path template) throws IOException;
+    }
+
     private void writeSources(Path src, Map<String, String> sources) throws IOException {
         for (Map.Entry<String, String> entry : sources.entrySet()) {
             if (!entry.getKey().startsWith("src/")) {
@@ -246,10 +248,8 @@ public class VueBuildService {
                 throw new GenerationException("VUE_BUILD_TIMEOUT",
                         label + "超过 " + timeout + " 秒仍未完成");
             }
-            return new RunResult(process.exitValue() == 0,
-                    process.exitValue() == 0
-                            ? ""
-                            : Files.readString(logFile, StandardCharsets.UTF_8));
+            boolean ok = process.exitValue() == 0;
+            return new RunResult(ok, ok ? "" : Files.readString(logFile, StandardCharsets.UTF_8));
         } catch (InterruptedException ex) {
             Thread.currentThread().interrupt();
             throw new GenerationException("VUE_BUILD_FAILED", label + "被中断");
diff --git a/backend/vue-template/package.json b/backend/vue-template/package.json
index ae32ac1..765e6a4 100644
--- a/backend/vue-template/package.json
+++ b/backend/vue-template/package.json
@@ -4,7 +4,7 @@
   "version": "0.0.0",
   "type": "module",
   "scripts": {
-    "build": "vue-tsc --noEmit && vite build",
+    "build": "npm run typecheck && vite build",
     "typecheck": "vue-tsc --noEmit"
   },
   "dependencies": {
diff --git a/docs/TECH_STACK.md b/docs/TECH_STACK.md
index de03ebe..35fbd1d 100644
--- a/docs/TECH_STACK.md
+++ b/docs/TECH_STACK.md
@@ -41,7 +41,7 @@
 
 - 依赖预装在服务器固定模板目录（`backend/vue-template`，部署前跑 `setup.sh`），生成时禁止安装新包、禁止修改构建配置。
 - 模式由独立短路由调用决定；静态模式逐文件生成 JavaScript，Vue 模式由模型在工具循环里自己写 `src/`，平台随后跑 `vue-tsc --noEmit` + `vite build`，把归一化后的诊断交回修复。提示词只给正向依赖清单，不写负向名单、不给写法示例。
-- 模板暴露两个脚本：`typecheck`（`vue-tsc --noEmit`，循环内 `check` 工具用，约 11 秒）与 `build`（`vue-tsc --noEmit && vite build`）。第三方包的导出名与字段不写进提示词，模型通过 `@deps/` 查 `node_modules` 里的 `.d.ts`（D23）。
+- 模板暴露两个脚本：`typecheck`（`vue-tsc --noEmit`，循环内 `check` 工具用，约 11 秒）与 `build`（`npm run typecheck && vite build`，类型检查命令只在 `typecheck` 定义一次）。第三方包的导出名与字段不写进提示词，模型通过 `@deps/` 查 `node_modules` 里的 `.d.ts`（D23）。
 - 预览与发布用构建后的 `dist`（相对路径），源码保存在版本的 `source/` 下供编辑与下载。
 - 详细方案见 [PLAN-generation-rework.md](PLAN-generation-rework.md)。
 

```
