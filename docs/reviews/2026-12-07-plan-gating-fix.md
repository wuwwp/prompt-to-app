# 审查单：plan-gating-fix

- 生成时间：2026/12/7 16:23:43
- 基线：a62117e
- 仓库：D:\yupiProject\one-to-all

## 需求

（未提供 --requirement；请按改动内容与 docs/REQUIREMENTS.md 相关条目判断）

## 改动摘要

CLAUDE.md                                          |  3 ++-
 .../com/onetoall/generation/agent/EditAgent.java   | 10 ++++++--
 .../com/onetoall/generation/ai/EditPrompts.java    |  8 +++----
 .../onetoall/generation/ai/VueProjectPrompts.java  |  2 +-
 .../onetoall/generation/agent/EditAgentTest.java   | 20 +++++++++++++++-
 docs/ENGINEERING_LOG.md                            |  2 +-
 docs/REVIEW.md                                     | 15 ++++++++++++
 docs/STATUS.md                                     |  2 +-
 scripts/review.mjs                                 | 27 ++++++++++++++--------
 9 files changed, 69 insertions(+), 20 deletions(-)

## 证据

工作区状态：
 M CLAUDE.md
 M backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
 M backend/src/main/java/com/onetoall/generation/ai/EditPrompts.java
 M backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
 M backend/src/test/java/com/onetoall/generation/agent/EditAgentTest.java
 M docs/ENGINEERING_LOG.md
 M docs/STATUS.md
 M scripts/review.mjs
?? docs/reviews/2026-12-07-plan-gating.md


mvn test：Tests run: 192, Failures: 0, Errors: 0, Skipped: 0；退出码 0

mvn test 尾部：
ep 1 tool=read_file action=read_file
16:23:32.452 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 2 tool=replace_in_file action=replace_in_file
16:23:32.454 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 3 tool=finish action=finish
16:23:32.462 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 1 tool=read_file action=read_file
16:23:32.463 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 2 tool=read_file action=read_file
16:23:32.463 [main] WARN com.onetoall.generation.service.EditService -- edit failed, taskId=7, code=EDIT_NOT_FINISHED, message=����޸�û����ɣ����Ի���˵������
16:23:32.471 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 1 tool=read_file action=read_file
16:23:32.473 [main] INFO com.onetoall.generation.agent.EditAgent -- edit step 2 tool=finish action=finish
16:23:32.474 [main] WARN com.onetoall.generation.service.EditService -- edit failed, taskId=7, code=NO_CHANGES, message=���û���޸��κ��ļ�
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.263 s -- in com.onetoall.generation.service.EditServiceTest
[INFO] Running com.onetoall.generation.service.GenerationServiceTest
16:23:32.532 [main] INFO com.onetoall.generation.service.GenerationService -- file check failed, retrying, path=index.html, errors=[index.html ������δ��Ȩ���ⲿ��Դ��https://evil.example/x.js]
16:23:32.535 [main] INFO com.onetoall.generation.service.GenerationService -- file check failed, retrying, path=index.html, errors=[index.html ������δ��Ȩ���ⲿ��Դ��https://evil.example/x.js]
16:23:32.543 [main] WARN com.onetoall.generation.service.GenerationService -- generation failed, taskId=7, code=CHECK_FAILED, message=index.html δͨ����飺index.html ������δ��Ȩ���ⲿ��Դ��https://evil.example/x.js�����Զ����� 2 ����δͨ�������Բ���˵�����ٷ�һ�Σ�
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.124 s -- in com.onetoall.generation.service.GenerationServiceTest
[INFO] Running com.onetoall.generation.service.VersionServiceRollbackTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.044 s -- in com.onetoall.generation.service.VersionServiceRollbackTest
[INFO] Running com.onetoall.generation.service.VersionServiceTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.006 s -- in com.onetoall.generation.service.VersionServiceTest
[INFO] Running com.onetoall.generation.vue.BuildDiagnosticsTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.012 s -- in com.onetoall.generation.vue.BuildDiagnosticsTest
[INFO] Running com.onetoall.generation.vue.RouteContractTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.014 s -- in com.onetoall.generation.vue.RouteContractTest
[INFO] Running com.onetoall.generation.vue.VueBuildServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 10.68 s -- in com.onetoall.generation.vue.VueBuildServiceTest
[INFO] Running com.onetoall.generation.vue.VueFilesTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.005 s -- in com.onetoall.generation.vue.VueFilesTest
[INFO] Running com.onetoall.messaging.OutboxRelayTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.005 s -- in com.onetoall.messaging.OutboxRelayTest
[INFO] Running com.onetoall.quota.service.QuotaServiceTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.224 s -- in com.onetoall.quota.service.QuotaServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 192, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  24.190 s
[INFO] Finished at: 2026-12-07T16:23:43+08:00
[INFO] ------------------------------------------------------------------------

## 相关约束

底线见 CLAUDE.md「架构不变量」，核对清单见 docs/REVIEW.md。只判断本次改动是否违反其中与改动相关的条目。

## 审查要求

按 docs/REVIEW.md 的输出格式与五条硬规则一次性给出结论。自己跑 git diff 核对，不轻信本单摘要。

## 完整 diff

```diff
diff --git a/CLAUDE.md b/CLAUDE.md
index ee80c81..68b7341 100644
--- a/CLAUDE.md
+++ b/CLAUDE.md
@@ -54,7 +54,7 @@ OneToAll（一生万物）：用自然语言生成可运行网页应用，支持
 - 静态模式逐文件规划；Vue 不逐文件生成，模型在工具循环里自己读写 `src/`，平台统一做类型检查与构建
 - 编辑（点选与文本修改）走模型工具循环；生成主链路仍由代码控制顺序，运行/构建失败后用同一套工具循环修复（最多 2 轮）
 - 工具动作走模型的原生工具调用（D22）：平台声明工具 schema、遍历全部 `tool_calls`、执行后以工具结果回传；显式开启并行工具调用，只取一个调用是错的
-- 工具集固定为 `plan` / `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `write_files` / `check` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络。声明顺序即契约：`plan` 首位、`finish` 末位、`check` 在 `finish` 之前（模型按顺序读工具）
+- 工具集固定为 `plan` / `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `write_files` / `check` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络。声明顺序即契约：`finish` 恒在末位，`check` 在平台具备类型检查能力时紧挨其前，`plan` 只在 Vue 首次生成时声明并排首位（模型按顺序读工具）
 - `check` 在整个工程上真跑一次类型检查（Vue 模板的 `npm run typecheck`），把归一化诊断返回给模型；模型写完一批文件应自查，不靠平台在 finish 时兜底
 - 第三方 API 的事实靠 `@deps/` 只读命名空间查：`read_file` / `search` / `list_files` 指向已安装依赖的 `.d.ts`，写操作一律拒绝；不在提示词里手抄 API 备忘
 - `write_files` 一次最多 20 个文件，单个文件失败只报该文件，不整批丢弃；首次生成优先用批量写，小改用 `replace_in_file`
@@ -97,6 +97,7 @@ OneToAll（一生万物）：用自然语言生成可运行网页应用，支持
 - 后端监听 `127.0.0.1:8123`，由 Nginx 对外
 - 模型输出格式/产物有问题时先优化提示词：写死输出契约，失败让模型按格式重写一次；不在代码里猜字段或用正则兜底
 - 提示词只写契约与目标，不写容易过期的环境事实：第三方 API 长什么样，让模型用 `@deps/` 现查、用 `check` 自检，不要把导出名/属性名手抄成备忘（D23）
+- 用户说「审一下」「审方案」时，按 `docs/REVIEW.md` 的「一键流程」执行：先出审查单（`node scripts/review.mjs`），再交给全新上下文的子代理，不要只解释规则
 - 碰架构不变量、不可逆操作或跨模块的改动，先按 `docs/REVIEW.md` 生成审查单，交给全新上下文的子代理独立审；打回后只审增量，同一处三轮不过就回头质疑方案
 - 确定性逻辑用单元测试驱动；模型交互用固定样例做契约测试；生成质量由评测集衡量，代码中不对模型输出写断言
 - 模型调用返回额度不足或欠费错误时，立即告知用户
diff --git a/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java b/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
index af3304e..5d2a895 100644
--- a/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
+++ b/backend/src/main/java/com/onetoall/generation/agent/EditAgent.java
@@ -217,13 +217,19 @@ public class EditAgent {
                             "动作不合法：" + ex.getMessage()));
                     continue;
                 }
-                String observation = execute(workspace, action, tools);
+                String observation;
+                if (EditAction.PLAN.equals(action.action()) && !withPlan) {
+                    // 声明层已经藏掉 plan，这里挡住手滑硬调：编辑/修复循环不接受工程契约
+                    observation = "当前流程不提供 plan；直接读文件开始实现";
+                } else {
+                    observation = execute(workspace, action, tools);
+                }
                 log.info("edit step {} tool={} action={}", steps, call.name(), action.action());
                 log.debug("edit step detail: action={} observation={}", action,
                         clip(observation, 160));
                 results.add(new ToolResult(call.id(), call.name(),
                         clip(observation, maxObservation)));
-                if (EditAction.PLAN.equals(action.action())) {
+                if (withPlan && EditAction.PLAN.equals(action.action())) {
                     contract = action.content();
                 }
                 if (EditAction.FINISH.equals(action.action())) {
diff --git a/backend/src/main/java/com/onetoall/generation/ai/EditPrompts.java b/backend/src/main/java/com/onetoall/generation/ai/EditPrompts.java
index e64419c..b7c51b2 100644
--- a/backend/src/main/java/com/onetoall/generation/ai/EditPrompts.java
+++ b/backend/src/main/java/com/onetoall/generation/ai/EditPrompts.java
@@ -35,8 +35,7 @@ public final class EditPrompts {
     /** Vue 产物只改 source 下的源码；构建配置与依赖清单由平台维护。 */
     public static final String VUE_SYSTEM = """
             你是资深 Vue 3 前端工程师，正在修改一个已经生成好的 Vue 工程。
-            你可以调用平台提供的工具：list_files、read_file、search、replace_in_file、write_file、
-            write_files、finish。每一步至少调用一个工具，不要用文字描述你要做什么。
+            工具以平台声明为准；每一步至少调用一个工具，不要用文字描述你要做什么。
 
             规则：
             1. 页面源码在 src/ 下；改之前先 read_file 或 search，确认现状。
@@ -44,8 +43,9 @@ public final class EditPrompts {
                多个文件一起改用 write_files。
             3. 不要修改 src/main.ts、vite.config.ts、package.json；这些由平台维护。
             4. 依赖只用 vue、vue-router、@arco-design/web-vue、echarts，不引入其它包。
-            5. 使用 TypeScript；改完调用 finish，平台会做类型检查与构建，
-               失败后会把错误交回，最多再修一轮。
+            5. 使用 TypeScript；改完先调用 check 自查，确认没有类型错误再调用 finish
+               （工具列表里没有 check 就直接 finish）。
+               平台还会做类型检查与构建，失败后会把错误交回，最多再修一轮。
             6. 用户通常只说「改成测试成功」「大一点」这类短句；按最直接的理解执行。
             7. """ + PromptSafety.GUARD_RULE + """
             """;
diff --git a/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java b/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
index 61bdf96..7205b73 100644
--- a/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
+++ b/backend/src/main/java/com/onetoall/generation/ai/VueProjectPrompts.java
@@ -95,7 +95,7 @@ public final class VueProjectPrompts {
                 查 @deps/ 下这个版本的真实类型声明，按声明改。
                 不要新增、删除或改名路由；页面跳转保持与路由表一致，优先用具名跳转。
                 不要修改 package.json、vite.config.ts、tsconfig.json、index.html、src/main.ts。
-                改完先调用 check 自查，没有类型错误再调用 finish。
+                改完先调用 check 自查，没有类型错误再调用 finish；工具列表里没有 check 就直接 finish。
                 """);
         return prompt.toString();
     }
diff --git a/backend/src/test/java/com/onetoall/generation/agent/EditAgentTest.java b/backend/src/test/java/com/onetoall/generation/agent/EditAgentTest.java
index dc808b7..3abab06 100644
--- a/backend/src/test/java/com/onetoall/generation/agent/EditAgentTest.java
+++ b/backend/src/test/java/com/onetoall/generation/agent/EditAgentTest.java
@@ -136,6 +136,20 @@ class EditAgentTest {
         assertThat(firstCheckOutput(gateway, 4)).contains("类型检查通过");
     }
 
+    @Test
+    void planIsRejectedWhenTheLoopHasNoPlanTool() {
+        RecordingGateway gateway = new RecordingGateway(
+                reply(call("plan", "{\"routes\":[{\"path\":\"/\",\"name\":\"home\"}],"
+                        + "\"pages\":[{\"name\":\"首页\"}]}")),
+                reply(call("finish", "{}")));
+
+        run(gateway, Map.of("index.html", "<h1>旧文字</h1>"));
+
+        assertThat(firstToolOutput(gateway, 1, "plan")).contains("当前流程不提供 plan");
+        assertThat(gateway.histories.get(1).stream().map(ToolExchange::userMessage))
+                .noneMatch(message -> message != null && message.contains("工程契约"));
+    }
+
     @Test
     void checkSaysItIsUnavailableWhenTheTaskCannotTypecheck() {
         RecordingGateway gateway = new RecordingGateway(
@@ -149,8 +163,12 @@ class EditAgentTest {
 
     /** 第 turn 轮的工具结果里，check 那一条的输出。 */
     private static String firstCheckOutput(RecordingGateway gateway, int turn) {
+        return firstToolOutput(gateway, turn, "check");
+    }
+
+    private static String firstToolOutput(RecordingGateway gateway, int turn, String name) {
         return gateway.histories.get(turn).getLast().results().stream()
-                .filter(result -> "check".equals(result.name()))
+                .filter(result -> name.equals(result.name()))
                 .map(ModelGateway.ToolResult::output)
                 .findFirst()
                 .orElseThrow();
diff --git a/docs/ENGINEERING_LOG.md b/docs/ENGINEERING_LOG.md
index fd639f4..b87690b 100644
--- a/docs/ENGINEERING_LOG.md
+++ b/docs/ENGINEERING_LOG.md
@@ -321,7 +321,7 @@
 
 **现象**：`/simplify` 那轮重构（去重、抽公共方法）自测 179 个测试全绿、行为"等价"，但交给全新上下文的审查单后被打回：`EditTools` 的 `check` 描述改成「整个工程」，`VueProjectPrompts` 第 53 行仍写「当前文件」；同时 `TextSearch` 的 `shown` 去重让 `@deps/` 搜索不再重复输出重叠上下文行——两处都是模型可见行为的变更，且都没有测试断言。
 **原因**：工具描述与工具输出属于模型契约，和代码行为是两条线；"测试全绿"只证明代码没坏，不证明契约没变。这两处变更发生在重构顺手之间，作者视角看不到，独立审查才对比得出来。
-**方案**：提示词与工具描述统一为「整个工程」；`@deps/` 去重保留（信息相同，只去掉重复行）并补 `TextSearchTest`；`EditToolsTest` 断言 `plan` 在首位、`finish` 在末位、`check` 在 `finish` 之前、`read_file` 提到 `@deps`。工具声明顺序确定为契约顺序（原先 `plan` 排在 `finish` 之后）。
+**方案**：提示词与工具描述统一为「整个工程」；`@deps/` 去重保留（信息相同，只去掉重复行）并补 `TextSearchTest`；`EditToolsTest` 断言 `finish` 在末位、`check` 在 `finish` 之前、`read_file` 提到 `@deps`。随后第二轮审查又发现 `plan` 在编辑/修复循环里也会被声明并首位置顶，于是改成只在 Vue 首次生成时声明（`EditAgentRequest.plan`），编辑与修复循环不出现 `plan`，声明层与调度层各挡一次。
 **验证**：追加 6 个用例，185 个后端测试通过；`cd backend && mvn test` 跑出 `BUILD SUCCESS`。
 
 ## 2. 业务流程（主要模块）
diff --git a/docs/REVIEW.md b/docs/REVIEW.md
index 70bde19..4e7d0b8 100644
--- a/docs/REVIEW.md
+++ b/docs/REVIEW.md
@@ -7,6 +7,21 @@
 - 必须：碰架构不变量（配额、发布、版本落盘、任务流转、生成主链路、工具边界）、不可逆操作、跨模块改动
 - 可跳过：文档、文案、单文件内的小修
 
+## 触发词
+
+用户说「审一下」「审方案」「审查」任意一个，即表示跑下面的完整流程，不需要再解释；「审方案」看还没落地的设计，「审一下」看最近改动。
+
+DSH 的斜杠命令由插件直接执行、不进模型，所以这里用固定短语而不是 `/review`。
+
+## 一键流程
+
+1. 定对象：一句话说明审的是方案还是改动、范围到哪
+2. 生成审查单：`node scripts/review.mjs --task <短名> [--base <git ref>] [--tests]`，产出 `docs/reviews/<日期>-<短名>.md`
+3. 起一个全新上下文的子代理当审查者：只给它审查单、本文件、仓库路径，要求按「输出格式」一次性给结论；我们之间的对话一个字都不给
+4. 按结论处理：阻断项逐条修；非阻断项要么修，要么写清不修的理由
+5. 打回后只审增量（`--base <上次审查的 commit>`）；同一处三轮不过就停下来质疑方案
+6. 汇报：结论、改了什么、验证命令与原始输出、还有哪些没验证
+
 ## 怎么生成
 
 ```bash
diff --git a/docs/STATUS.md b/docs/STATUS.md
index b693054..d8a1c75 100644
--- a/docs/STATUS.md
+++ b/docs/STATUS.md
@@ -5,7 +5,7 @@
 ## 当前
 
 - 阶段：5 观测与防护已完成（D20）；生成体验重做已实现（D21）；生成效率与修复稳定性的 4 个改动已实现（D22）；依赖事实与循环内自检已实现（D23）
-- 进行中：独立审查机制已建立（`docs/REVIEW.md` + `scripts/review.mjs` 生成审查单，全新上下文子代理只看单子与 diff）；simplify 重构那笔被打回并已修完——`check` 工具描述与提示词统一为「整个工程」、工具声明顺序锁定为 plan 首位 / finish 末位、`@deps` 去重补了断言
+- 进行中：独立审查机制已建立（`docs/REVIEW.md` + `scripts/review.mjs` 生成审查单，全新上下文子代理只看单子与 diff）；simplify 重构那笔被打回并已修完——`check` 工具描述与提示词统一为「整个工程」、`@deps` 去重补了断言、工具声明顺序改为 `finish` 末位 / `check` 紧挨其前 / `plan` 只在 Vue 首次生成时出现
 - 下一步：提交本轮；跑点选修改回归、复杂用例与 10 条测试集；再看是否压缩工具历史（写文件参数与 `check` 结果仍占大量 prompt token）
 - 阻塞：无
 - 测试：185 个后端单元测试通过（含 Vue 模板真实构建与真实类型检查、工具契约顺序与行搜索用例）；本轮未改前端
diff --git a/scripts/review.mjs b/scripts/review.mjs
index 8ee00f3..b604fbd 100644
--- a/scripts/review.mjs
+++ b/scripts/review.mjs
@@ -49,18 +49,27 @@ const requirement = requirementFile
 
 let evidence = `工作区状态：\n${status || '（干净）'}`;
 if (withTests) {
+  let output;
+  let exitCode;
   try {
-    const output = execFileSync('mvn', ['-q', 'test'], {
-      cwd: join(root, 'backend'),
-      encoding: 'utf8',
-      maxBuffer: 64 * 1024 * 1024,
-      shell: true,
-    });
-    evidence += `\n\nmvn test 尾部：\n${output.slice(-4000)}`;
+    output = String(
+      execFileSync('mvn', ['test'], {
+        cwd: join(root, 'backend'),
+        encoding: 'utf8',
+        maxBuffer: 64 * 1024 * 1024,
+        shell: true,
+      }),
+    );
+    exitCode = 0;
   } catch (error) {
-    const output = `${error.stdout ?? ''}${error.stderr ?? ''}`;
-    evidence += `\n\nmvn test 失败，尾部输出：\n${output.slice(-6000)}`;
+    output = `${error.stdout ?? ''}${error.stderr ?? ''}`;
+    exitCode = error.status ?? 1;
   }
+  // surefire 的汇总行在最后，单独摘出来，审查单本身就能证明绿没绿
+  const summaries = [...output.matchAll(/Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+/g)];
+  const summary = summaries.length > 0 ? summaries[summaries.length - 1][0] : '（没有找到 Tests run 汇总行）';
+  evidence += `\n\nmvn test：${summary}；退出码 ${exitCode}`;
+  evidence += `\n\nmvn test 尾部：\n${exitCode === 0 ? output.slice(-4000) : output.slice(-6000)}`;
 }
 
 const date = new Date().toISOString().slice(0, 10);

```
