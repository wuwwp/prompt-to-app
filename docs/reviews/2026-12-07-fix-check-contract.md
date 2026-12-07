# 审查单：fix-check-contract

- 生成时间：2026/12/7 13:53:39
- 基线：508d618
- 仓库：D:\yupiProject\one-to-all

## 需求

（未提供 --requirement；请按改动内容与 docs/REQUIREMENTS.md 相关条目判断）

## 改动摘要

CLAUDE.md                                          |  4 +-
 .../com/onetoall/generation/agent/EditTools.java   | 30 +++++++------
 .../onetoall/generation/ai/VueProjectPrompts.java  |  2 +-
 .../onetoall/generation/agent/EditToolsTest.java   | 52 ++++++++++++++++++++++
 .../onetoall/generation/agent/TextSearchTest.java  | 32 +++++++++++++
 docs/ENGINEERING_LOG.md                            |  7 +++
 docs/STATUS.md                                     |  6 +--
 docs/modules/EDITING.md                            |  4 +-
 8 files changed, 117 insertions(+), 20 deletions(-)

## 证据

工作区状态：
（干净）

## 相关约束

底线见 CLAUDE.md「架构不变量」，核对清单见 docs/REVIEW.md。只判断本次改动是否违反其中与改动相关的条目。

## 审查要求

按 docs/REVIEW.md 的输出格式与五条硬规则一次性给出结论。自己跑 git diff 核对，不轻信本单摘要。

## 完整 diff

```diff
diff --git a/CLAUDE.md b/CLAUDE.md
index c299809..ee80c81 100644
--- a/CLAUDE.md
+++ b/CLAUDE.md
@@ -54,8 +54,8 @@ OneToAll（一生万物）：用自然语言生成可运行网页应用，支持
 - 静态模式逐文件规划；Vue 不逐文件生成，模型在工具循环里自己读写 `src/`，平台统一做类型检查与构建
 - 编辑（点选与文本修改）走模型工具循环；生成主链路仍由代码控制顺序，运行/构建失败后用同一套工具循环修复（最多 2 轮）
 - 工具动作走模型的原生工具调用（D22）：平台声明工具 schema、遍历全部 `tool_calls`、执行后以工具结果回传；显式开启并行工具调用，只取一个调用是错的
-- 工具集固定为 `plan` / `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `write_files` / `check` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络
-- `check` 在当前文件上真跑一次类型检查（Vue 模板的 `npm run typecheck`），把归一化诊断返回给模型；模型写完一批文件应自查，不靠平台在 finish 时兜底
+- 工具集固定为 `plan` / `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `write_files` / `check` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络。声明顺序即契约：`plan` 首位、`finish` 末位、`check` 在 `finish` 之前（模型按顺序读工具）
+- `check` 在整个工程上真跑一次类型检查（Vue 模板的 `npm run typecheck`），把归一化诊断返回给模型；模型写完一批文件应自查，不靠平台在 finish 时兜底
 - 第三方 API 的事实靠 `@deps/` 只读命名空间查：`read_file` / `search` / `list_files` 指向已安装依赖的 `.d.ts`，写操作一律拒绝；不在提示词里手抄 API 备忘
 - `write_files` 一次最多 20 个文件，单个文件失败只报该文件，不整批丢弃；首次生成优先用批量写，小改用 `replace_in_file`
 - 工具只能访问当前应用目录；路径 normalize 后必须仍在根内，拒绝绝对路径、`..`、符号链接逃逸；单文件与总写入有上限
diff --git a/backend/src/main/java/com/onetoall/generation/agent/EditTools.java b/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
index 8a71974..247de18 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/EditTools.java
@@ -28,7 +28,23 @@ public final class EditTools {
             {"type":"object","properties":{}}""");
 
     /** 工具声明是常量：只在平台能力不同的两种组合之间选择，不随每次调用重建。 */
+    private static final ModelGateway.ToolDescriptor PLAN_TOOL = new ModelGateway.ToolDescriptor(
+            "plan",
+            "记录工程契约（仅 Vue 首次生成的第一步使用）：路由表、数据模型、页面清单",
+            """
+            {"type":"object","properties":{
+            "routes":{"type":"array","items":{"type":"object","properties":{
+            "path":{"type":"string"},"name":{"type":"string"},"title":{"type":"string"}},
+            "required":["path","name"]}},
+            "data":{"type":"string","description":"数据结构与存储方式"},
+            "pages":{"type":"array","items":{"type":"object","properties":{
+            "name":{"type":"string"},"sections":{"type":"array","items":{"type":"string"}},
+            "actions":{"type":"array","items":{"type":"string"}}}}}},
+            "required":["routes","pages"]}""");
+
+    /** 顺序即契约：先 plan 定契约，最后 finish 收尾，中间读写与自查。 */
     private static final List<ModelGateway.ToolDescriptor> BASE = List.of(
+            PLAN_TOOL,
             new ModelGateway.ToolDescriptor("list_files",
                     "列出工作区文件；dir 可选，例如 src/，省略表示全部。dir 以 @deps/ 开头时列出依赖里的类型声明",
                     """
@@ -70,19 +86,7 @@ public final class EditTools {
             new ModelGateway.ToolDescriptor("finish",
                     "完成修改，把当前文件交给平台检查；没有改动不要调用",
                     """
-                    {"type":"object","properties":{}}"""),
-            new ModelGateway.ToolDescriptor("plan",
-                    "记录工程契约（仅 Vue 首次生成的第一步使用）：路由表、数据模型、页面清单",
-                    """
-                    {"type":"object","properties":{
-                    "routes":{"type":"array","items":{"type":"object","properties":{
-                    "path":{"type":"string"},"name":{"type":"string"},"title":{"type":"string"}},
-                    "required":["path","name"]}},
-                    "data":{"type":"string","description":"数据结构与存储方式"},
-                    "pages":{"type":"array","items":{"type":"object","properties":{
-                    "name":{"type":"string"},"sections":{"type":"array","items":{"type":"string"}},
-                    "actions":{"type":"array","items":{"type":"string"}}}}}},
-                    "required":["routes","pages"]}""")
+                    {"type":"object","properties":{}}""")
     );
 
     private static final List<ModelGateway.ToolDescriptor> WITH_CHECK = insertCheck(BASE);
diff --git a/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java b/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
index 00169e8..4de58e7 100644
--- a/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
+++ b/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
@@ -50,7 +50,7 @@ public final class VueProjectPrompts {
             - 不引入未安装的包，不用复杂泛型、装饰器或没必要的花活。
             - 类型检查执行 vue-tsc --noEmit：ref 用 .value，props 与事件参数写明类型，import 路径大小写一致。
             - 首次创建页面或整页重写时用 write_files 一次提交多个文件，减少往返；只改几行时用 replace_in_file。
-            - check 会在当前文件上真跑一次 vue-tsc：写完一批文件就调用它，按返回的文件与行号改到没有错误；
+            - check 会在整个工程的源码上真跑一次 vue-tsc：写完一批文件就调用它，按返回的文件与行号改到没有错误；
               不要等到 finish 才发现类型错误。
             - 改完调用 finish。平台随后做构建、逐路由打开和跳转契约检查，失败会把错误交回给你修。
             - 交付标准：用户会把它当可用产品打开，不要交占位页、不要只有标题的空页面、不要点了没反应的假按钮。
diff --git a/backend/src/test/java/com/onetoall/generation/agent/EditToolsTest.java b/backend/src/test/java/com/onetoall/generation/agent/EditToolsTest.java
new file mode 100644
index 0000000..78a37d6
--- /dev/null
+++ b/backend/src/test/java/com/onetoall/generation/agent/EditToolsTest.java
@@ -0,0 +1,52 @@
+package com.onetoall.generation.agent;
+
+import com.onetoall.generation.ai.ModelGateway;
+import org.junit.jupiter.api.Test;
+
+import java.util.List;
+
+import static org.assertj.core.api.Assertions.assertThat;
+
+/**
+ * 工具声明就是模型看到的契约：顺序、可见性和适用范围都不能悄悄变。
+ */
+class EditToolsTest {
+
+    private static List<String> names(boolean withCheck) {
+        return EditTools.descriptors(withCheck).stream().map(ModelGateway.ToolDescriptor::name).toList();
+    }
+
+    @Test
+    void checkIsOnlyOfferedWhenThePlatformCanRunTypecheck() {
+        assertThat(names(false)).doesNotContain("check");
+        assertThat(names(true)).contains("check");
+    }
+
+    @Test
+    void planComesFirstAndFinishLast() {
+        List<String> names = names(true);
+
+        assertThat(names.get(0)).isEqualTo("plan");
+        assertThat(names.get(names.size() - 1)).isEqualTo("finish");
+        assertThat(names.indexOf("check")).isLessThan(names.indexOf("finish"));
+    }
+
+    @Test
+    void checkCoversTheWholeProjectBecauseThatIsWhatActuallyRuns() {
+        assertThat(EditTools.descriptors(true)).anySatisfy(tool -> {
+            if (tool.name().equals("check")) {
+                assertThat(tool.description()).contains("整个工程");
+            }
+        });
+    }
+
+    @Test
+    void readFilePointsAtDependencyTypings() {
+        assertThat(EditTools.descriptors(false))
+                .filteredOn(tool -> tool.name().equals("read_file"))
+                .singleElement()
+                .extracting(ModelGateway.ToolDescriptor::description)
+                .asString()
+                .contains("@deps");
+    }
+}
diff --git a/backend/src/test/java/com/onetoall/generation/agent/TextSearchTest.java b/backend/src/test/java/com/onetoall/generation/agent/TextSearchTest.java
new file mode 100644
index 0000000..6586b1f
--- /dev/null
+++ b/backend/src/test/java/com/onetoall/generation/agent/TextSearchTest.java
@@ -0,0 +1,32 @@
+package com.onetoall.generation.agent;
+
+import org.junit.jupiter.api.Test;
+
+import static org.assertj.core.api.Assertions.assertThat;
+
+/**
+ * 行搜索是工具给模型的原始输出：重叠的上下文只出现一次，超限后明确告诉模型结果被截断。
+ */
+class TextSearchTest {
+
+    @Test
+    void overlappingContextLinesAreReportedOnce() {
+        String content = "a\nfoo1\nb\nfoo2\nc";
+
+        TextSearch.Result result = TextSearch.scan("x.ts", content, "foo", 1, 10);
+
+        assertThat(result.matched()).isEqualTo(2);
+        assertThat(result.truncated()).isFalse();
+        assertThat(result.text()).containsOnlyOnce("x.ts:3: b");
+        assertThat(result.text()).contains("x.ts:2: foo1", "x.ts:4: foo2");
+    }
+
+    @Test
+    void stopsAtTheLimitAndSaysSo() {
+        TextSearch.Result result = TextSearch.scan("x.ts", "foo\nfoo\nfoo", "foo", 0, 2);
+
+        assertThat(result.matched()).isEqualTo(2);
+        assertThat(result.truncated()).isTrue();
+        assertThat(result.text().lines()).hasSize(2);
+    }
+}
diff --git a/docs/ENGINEERING_LOG.md b/docs/ENGINEERING_LOG.md
index f11c491..fd639f4 100644
--- a/docs/ENGINEERING_LOG.md
+++ b/docs/ENGINEERING_LOG.md
@@ -317,6 +317,13 @@
 - 删掉 SYSTEM 里两段手抄备忘，改成「查事实，不要凭记忆猜第三方 API」与「写完一批就 check」。
 **验证**：任务 163（同一旅行计划需求，`qwen3.7-flash`）一次通过：165 秒、23 步、0 轮修复，`/destination/:id` 三个页面齐全，跳转全部 `router.push({ name: ... })`；对比任务 160/161/162 分别 273 秒、415 秒、223 秒且全部失败。179 个后端测试通过（新增 `DependencyDocsTest`、`check` 回喂与只读拒绝用例）。
 
+### P50 重构把工具契约改成了两套说法
+
+**现象**：`/simplify` 那轮重构（去重、抽公共方法）自测 179 个测试全绿、行为"等价"，但交给全新上下文的审查单后被打回：`EditTools` 的 `check` 描述改成「整个工程」，`VueProjectPrompts` 第 53 行仍写「当前文件」；同时 `TextSearch` 的 `shown` 去重让 `@deps/` 搜索不再重复输出重叠上下文行——两处都是模型可见行为的变更，且都没有测试断言。
+**原因**：工具描述与工具输出属于模型契约，和代码行为是两条线；"测试全绿"只证明代码没坏，不证明契约没变。这两处变更发生在重构顺手之间，作者视角看不到，独立审查才对比得出来。
+**方案**：提示词与工具描述统一为「整个工程」；`@deps/` 去重保留（信息相同，只去掉重复行）并补 `TextSearchTest`；`EditToolsTest` 断言 `plan` 在首位、`finish` 在末位、`check` 在 `finish` 之前、`read_file` 提到 `@deps`。工具声明顺序确定为契约顺序（原先 `plan` 排在 `finish` 之后）。
+**验证**：追加 6 个用例，185 个后端测试通过；`cd backend && mvn test` 跑出 `BUILD SUCCESS`。
+
 ## 2. 业务流程（主要模块）
 
 > 生成、编辑、预览与发布的流程见 `modules/`，这里只记没有模块文档的部分。
diff --git a/docs/STATUS.md b/docs/STATUS.md
index 0ae3044..b693054 100644
--- a/docs/STATUS.md
+++ b/docs/STATUS.md
@@ -5,10 +5,10 @@
 ## 当前
 
 - 阶段：5 观测与防护已完成（D20）；生成体验重做已实现（D21）；生成效率与修复稳定性的 4 个改动已实现（D22）；依赖事实与循环内自检已实现（D23）
-- 进行中：同一旅行计划用例连跑两次都成功（0 轮修复 / 1 轮修复），准备提交
-- 下一步：跑点选修改回归、复杂用例与 10 条测试集；再看是否压缩工具历史（写文件参数与 check 结果仍占大量 prompt token）
+- 进行中：独立审查机制已建立（`docs/REVIEW.md` + `scripts/review.mjs` 生成审查单，全新上下文子代理只看单子与 diff）；simplify 重构那笔被打回并已修完——`check` 工具描述与提示词统一为「整个工程」、工具声明顺序锁定为 plan 首位 / finish 末位、`@deps` 去重补了断言
+- 下一步：提交本轮；跑点选修改回归、复杂用例与 10 条测试集；再看是否压缩工具历史（写文件参数与 `check` 结果仍占大量 prompt token）
 - 阻塞：无
-- 测试：179 个后端单元测试通过（含 Vue 模板真实构建与真实类型检查）；前端 `npm run build` 通过
+- 测试：185 个后端单元测试通过（含 Vue 模板真实构建与真实类型检查、工具契约顺序与行搜索用例）；本轮未改前端
 - 开发环境：远程 VM 的 `onetoall-rabbitmq` 已启动；本机经 SSH 隧道访问 `5672` / `15672`，管理界面 http://127.0.0.1:15672；后端管理端口 `127.0.0.1:8124` 暴露健康检查与 Prometheus 指标，Prometheus + Grafana 为可选 compose profile（连接信息见不入库的 `docs/internal/env.md`）
 - 最近验证（2026-12-06）：`8124/actuator/health` 返回 UP，`/actuator/prometheus` 输出 `onetoall_*` 指标；同一用户第 11 次任务请求返回 429 + `Retry-After: 58`，换一个用户不受影响；管理员获取近 7 天看板 200（113 个任务、成功率 71.7%、成本 0.3355 元），普通用户 403、未登录 401
 - 生成体验重做（2026-12-06）：Flyway V11 已应用；路由改为独立短调用决定 static / vue；Vue 改为模型在工具循环里写工程，写完统一跑 `vue-tsc --noEmit && vite build`；169 个后端测试与前端构建通过
diff --git a/docs/modules/EDITING.md b/docs/modules/EDITING.md
index 09ebb4e..1bbdfd4 100644
--- a/docs/modules/EDITING.md
+++ b/docs/modules/EDITING.md
@@ -45,9 +45,11 @@
 | `replace_in_file` | `path`、`search`、`replace` | `search` 在文件中恰好出现一次才替换 |
 | `write_file` | `path`、`content` | 新建文件或整文件重写 |
 | `write_files` | `files`（最多 20 个） | 一次写多个文件；逐个校验与写盘，失败只报具体文件 |
-| `check` | 无 | 在当前文件上真跑一次类型检查（Vue 模板的 `npm run typecheck`），返回归一化诊断；没有类型检查能力时明确告知 |
+| `check` | 无 | 在整个工程上真跑一次类型检查（Vue 模板的 `npm run typecheck`），返回归一化诊断；没有类型检查能力时明确告知 |
 | `finish` | 无 | 声明完成，平台开始检查 |
 
+声明顺序即契约：`plan` 在首位、`finish` 在末位，`check` 插在 `finish` 之前；`EditToolsTest` 锁住这个顺序，因为模型按声明顺序读工具。
+
 工具通过模型 API 的原生工具调用声明（D22），参数用 JSON Schema 约束；平台遍历一次响应里的全部 `tool_calls`，并显式开启并行工具调用。不提供删除文件、执行命令、访问网络。局部修改一律用 `replace_in_file`：0 次提示重新读取，多次提示带上更多上下文或改用 `write_file`；不使用「替换所有匹配」。
 
 `@deps/` 是只读命名空间：`read_file` / `search` / `list_files` 指向应用已安装依赖的类型声明（`.d.ts`），让模型查这个版本真实的导出名与字段，而不是凭记忆猜；`write` / `replace` 对 `@deps` 下的路径一律拒绝。扫描有上限：单次读取 40000 字符、搜索最多 20 条命中、最多扫描 400 个文件 / 6 MB。

```
