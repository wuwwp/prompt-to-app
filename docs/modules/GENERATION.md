# 生成链路

> 何时读：改生成提示词、规划、静态检查、运行检查、上下文拼装或任务事件时。

## 自动功能验收

生成和修改的产物通过构建与基础运行检查后，`AcceptanceService` 获取草稿界面摘要，并根据本次用户要求制定验收计划。计划只允许使用浏览器的受限操作和断言。表单优先使用可访问标签或稳定 ID，动态结果必须先在同一项中执行产生数据的操作，再核对结果。每项使用独立浏览器存储，只访问验收草稿。跨设备同步、真实外部数据和无法操作的要求可以保留为未验证。移动端检查覆盖 390 像素下的横向溢出。

验收步骤错误或缺少完成判断所需的操作时，在原任务预算内追加至多一次计划修正。保留原有可执行项，仍无法执行的项记录为未验证。要求核对输入框标签时，以可访问名称为准。

若有失败项且还有修复次数和模型预算，平台最多追加一次功能修复，并用同一计划复测。保留已有通过项且至少修好一个失败项才采用修订产物。任务接口的 `acceptanceReport` 保存逐项要求、已执行步骤和结果，工作台在「功能验收」中展示报告及任务执行估算费用。任务成功状态表示已产出预览，各项功能状态以报告为准。

## 调用链

```
新建应用：对话梳理需求（POST /api/apps/{id}/discussion）
  → 模型返回 action=discuss 或 generate，大白话总结；确认后存 app.requirement_brief
  → 用户确认（或 AI 判断要求清楚）→ 创建生成任务
创建任务（TaskController → TaskService）
  → app 行锁内写入 generation_task，状态 queued
  → 预扣配额，与任务同事务写本地消息表（outbox）
  → 转发员发到 RabbitMQ，后台消费者领取（queued → running），与 SSE 连接无关
  → 路由：独立短调用决定 static / vue（用户不可见）
  → static：规划 1–3 个文件 → 逐文件生成（流式，CodeProtocol 解析；截断看 finish_reason）
  → vue：模型在工具循环里读模板、写 src/（不逐文件喂提示词）；可随时用 check 工具跑一次类型检查
  → 静态检查（只查交付与安全）
  → Vue：在固定模板里 vue-tsc --noEmit + vite build，产物 dist 放根目录
  → 运行/构建检查（PlaywrightRuntimeChecker）
      失败 → 工具循环修复（读文件、搜索、替换/整文件重写），最多 2 轮
  → 通过 → VersionService.save(source=generate)
  → 事件 done；前端刷新预览与对话
```

讨论回合按轮预扣 3 分，按实际 token 多退少补；`chat_message` 记录 prompt/completion token、成本、模型与 action。生成任务使用 `requirement_brief` + 最近 3 条修改 + 当前文件，不塞完整聊天。

任务由 `TaskConsumer` 的 RabbitMQ 消费者执行，SSE 接口只回放并跟随事件日志；浏览器断开不影响任务。检查点会读取取消标记（见「任务运行时」）。

## 任务运行时

> 阶段 4.5：RabbitMQ + 本地消息表（D19）。任务状态机与配额结算不变。

- 投递：创建任务的事务里同时写 `outbox_message`，提交后由转发员（默认每 1 秒）发到 RabbitMQ；broker 发布确认后标记 sent，失败按指数退避重试（2 秒起、封顶 60 秒）。这样任务提交与消息发送不会出现“一边成功一边失败”的窗口
- 队列拓扑：主队列 `onetoall.task.queue`；处理失败 nack → 死信交换机 → 重试队列 `onetoall.task.retry`（TTL 15 秒）→ 回到主队列；重试 3 次仍失败时消费端先标记任务失败并退款，再把消息停到死信队列 `onetoall.task.dlq`（保留 7 天，不再消费）
- 消费：`@RabbitListener` 手动 ACK、prefetch 1、并发 2；消息只带 `taskId`，任务内容以数据库为准
- 幂等：`queued → running` 是一次条件更新，重复投递的消息拿到同一个任务时只有一个会执行，不会写出两个版本
- 存活：执行期间每 20 秒刷新 `task:alive:{id}`（60 秒过期）；扫描器每 15 秒检查运行中超过 120 秒且存活键已过期的任务，标记失败并退款
- 排队兜底：排队超过 30 分钟仍没人处理的任务标记失败并退款，避免长期占着应用的“进行中”名额
- 死信兜底：重试耗尽时由消费端完成失败与退款；消息停在 `onetoall.task.dlq`，保留 7 天供排查
- 扫描器只做三件事，按各自阈值调度：失联运行中任务失败（15 秒）、排队超时失败与已结束未结算补结算（60 秒）；不再负责重投或认领
- 取消：排队任务直接置 `canceled` 并退款；运行中任务写 `task:cancel:{id}`，执行方在下一个检查点（规划后、每个文件前、保存前）停下，不写版本、全额退款；模型调用与浏览器检查本身不可中断
- 事件：写进 Redis 列表，seq 从 1 连续递增；SSE 按 `Last-Event-ID` 回放，不重复不丢
- 部署形态：单实例运行 2 个消费线程；多实例共用同一个队列也可以，重复投递由任务状态挡住

上下文拼装规则：原始需求 + 本次要求 + 最近 3 条用户要求。最近几条只用于理解「再深一点」「刚才那个」这类指代，提示词说明当前文件才是最新状态；助手消息不进上下文。逐文件调用只给「需求 + 目标文件上一版全文 + 本轮已生成的其它文件」，旧文件只出现名字。

## 状态与数据

- `generation_task`：`status` 取 `queued` / `running` / `succeeded` / `failed` / `canceled`；`payload` 存任务参数；token 与 cost 按调用累计；`agent_steps` / `repair_rounds` 记录工具循环消耗；`model` 记录实际使用的模型；`reserved_points` 记录预扣积分，`quota_settled` 保证只结算一次
- `app_version`：每次成功生成一条全量快照，`source=generate`；版本行永不删除，被重试放弃的标 `abandoned=1`
- `app_file`：只保存当前文件树，保存时按 `(app_id, path)` + `hash` 增量写
- Vue 版本：根目录是构建后的 `dist`，源码在 `source/`；下载只打包 `source/`
- `chat_message.version_no`：绑定这条消息产出的版本；重试与回滚靠它定位；讨论消息的 token/成本/model/action 也在这里
- `outbox_message`：待发送 / 已发送的任务消息，`attempts` 与 `next_attempt_at` 控制退避；已发送记录保留 24 小时后清理
- SSE：事件写 Redis 列表，客户端按序号回放；`plan` / `delta` / `file` / `check` / `runtime` / `done`

## 失败边界

- 静态检查不通过：逐文件重试，仍不通过则任务失败，不写版本
- 运行检查不通过：工具循环修复最多 2 轮（静态每轮 12 步 / 120 秒），仍失败不写版本；磁盘保持原样
- Vue 构建或类型检查不通过：同样走工具循环修复并重新构建，最多 2 轮，每轮 12 步 / 300 秒；不会退回静态
- Vue 构建日志先归一化成 `{file,line,column,code,message}`，同一根因只保留一条并标出现次数，最多 20 条；`node_modules` 堆栈丢弃；解析不出结构化诊断才用原始日志尾部
- 模型在循环里可调用 `check`：真跑一次 `npm run typecheck`（`vue-tsc --noEmit`，约 11 秒），把同一份归一化诊断回给模型；`@deps/` 只读暴露已安装依赖的 `.d.ts`，供模型查真实导出名与字段（D23）
- 工具动作走原生工具调用，平台一次遍历全部 `tool_calls` 并按顺序执行；`write_files` 让首次生成一次提交多个文件
- 没有可用浏览器：跳过运行检查，不阻塞生成
- 模型输出被截断：`finish_reason` 为长度上限时明确提示“请精简或拆分”，按文件重试；代码不主动截断
- 断线：任务照常执行，事件留在日志里，重连按序号续传
- 取消：在检查点停下，不写版本、配额全额退还
- 消费者崩溃：未 ACK 的消息由 RabbitMQ 重新投递，任务状态挡住重复执行；存活键过期后由扫描器标记失败并退款
- RabbitMQ 不可用：任务与消息已同事务落库，broker 恢复后转发员自动补发；期间任务停在排队
- 处理连续失败：重试 3 次后任务标记失败并退款，消息停在死信队列供排查
- 重复提交：`Idempotency-Key` 相同返回同一任务；同一应用并发创建任务被应用行锁串行化

## 改动禁区

- 不引入 Agent 框架（D8）：规划、逐文件、检查、修复的顺序由代码控制
- 静态生成继续用文本协议；Vue 生成、编辑与失败修复用工具循环（D17）
- 不按提示词内容写断言，生成质量由评测集衡量；代码里只测协议解析与确定性逻辑
- 版本落盘统一走 `VersionService.save`，不要绕过它直接写 `app_version`
- 任务执行只能由后台消费者领取；SSE 接口不得再执行任务
- 任务消息必须写在业务事务的本地消息表里，不得在事务外直接发 MQ；转发员只在 broker 确认后标记 sent
- 消费端必须手动 ACK：成功 ACK，失败 nack 交给重试队列；不得让异常直接触发无限重新入队
- 重复投递只能靠 `queued → running` 条件更新与任务状态幂等，不得假设消息只到一次
- 配额结算必须经过 `quota_settled` 抢占；重复结算会重复退款
- 生成上下文不带助手消息，也不把历史文件全文塞进提示词
- 改提示词视为行为变更：阶段 6 有固定用例与基线报告，指标下降不合并

## 关键文件

- `DiscussionService` / `DiscussionPrompts`：对话式需求梳理、确认与计费
- `TaskController` / `TaskService`：创建任务、幂等、取消、事件订阅
- `TaskQueue` / `TaskConsumer` / `TaskSweeper` / `TaskRuntime`：消息落库、RabbitMQ 消费者、状态兜底扫描、存活与取消标记
- `OutboxRelay` / `TaskMessagePublisher` / `TaskRabbitConfig`：本地消息表转发员、发布确认、队列与死信拓扑
- `QuotaService`：预扣、按 token 结算、失败退还
- `GenerationService`：规划、逐文件生成、检查、重试、保存
- `TaskSupport` / `TaskPayload`：生成与编辑共用的任务辅助与参数
- `StaticChecker`：入口、引用、外链白名单、大小、CSS 外链图片、截断
- `VueBuildService`：固定模板内串行构建，产出 dist 与 source
- `PlaywrightRuntimeChecker`：临时草稿与无头浏览器检查
- `VersionService`：版本快照与文件树写入
