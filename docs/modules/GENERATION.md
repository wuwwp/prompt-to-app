# 生成链路

> 何时读：改生成提示词、规划、静态检查、运行检查、上下文拼装或任务事件时。

## 调用链

```
创建任务（TaskController → TaskService）
  → app 行锁内写入 generation_task，状态 queued
  → 预扣配额，事务提交后把任务 id 写进 Redis Stream
  → 后台消费者领取（queued → running），与 SSE 连接无关
  → 规划：页面结构与文件清单
  → 逐文件生成（流式，CodeProtocol 解析）
  → 静态检查（StaticChecker）
      失败 → 带错误重试，超过上限任务失败
  → 运行检查（PlaywrightRuntimeChecker）
      失败 → 带错误整体重写一轮
  → 通过 → VersionService.save(source=generate)
  → 事件 done；前端刷新预览与对话
```

任务由 `TaskWorker` 的消费者线程执行，SSE 接口只回放并跟随事件日志；浏览器断开不影响任务。检查点会读取取消标记（见「任务运行时」）。

## 任务运行时

> 阶段 4.5 将把队列替换为 RabbitMQ + 本地消息表（D19）；以下为迁移前的现状。

- 队列：Redis Stream `onetoall:tasks` + 消费者组 `onetoall-workers`；消息只带 `taskId`，任务内容以数据库为准
- 顺序：先提交事务，再投递；投递失败由扫描器补投。任务创建到执行之间不依赖任何 HTTP 连接
- 领取：`queued → running` 是一次条件更新，多个消费者同时拿到同一条消息也只有一个会执行
- 存活：执行期间每 20 秒刷新 `task:alive:{id}`（60 秒过期）；扫描器据此判断消费者是否还活着
- 扫描（每 15 秒）：排队超过 30 秒的任务重投；运行中超过 120 秒且存活键已过期的任务标记失败并退款；已结束但未结算的任务补结算；超过 5 分钟未确认的消息改投
- 取消：排队任务直接置 `canceled` 并退款；运行中任务写 `task:cancel:{id}`，执行方在下一个检查点（规划后、每个文件前、保存前）停下，不写版本、全额退款；模型调用与浏览器检查本身不可中断
- 事件：写进 Redis 列表，seq 从 1 连续递增；SSE 按 `Last-Event-ID` 回放，不重复不丢
- 部署形态：单实例运行多个消费者线程；多实例共用同一个消费者组也可以，但失联判定按单实例设计

上下文拼装规则：原始需求 + 本次要求 + 最近 3 条用户要求。最近几条只用于理解「再深一点」「刚才那个」这类指代，提示词说明当前文件才是最新状态；助手消息不进上下文。逐文件调用只给「需求 + 目标文件上一版全文 + 本轮已生成的其它文件」，旧文件只出现名字。

## 状态与数据

- `generation_task`：`status` 取 `queued` / `running` / `succeeded` / `failed` / `canceled`；`payload` 存任务参数；token 与 cost 按调用累计；`reserved_points` 记录预扣积分，`quota_settled` 保证只结算一次
- `app_version`：每次成功生成一条全量快照，`source=generate`；版本行永不删除，被重试放弃的标 `abandoned=1`
- `app_file`：只保存当前文件树，保存时按 `(app_id, path)` + `hash` 增量写
- `chat_message.version_no`：绑定这条消息产出的版本；重试与回滚靠它定位
- SSE：事件写 Redis 列表，客户端按序号回放；`plan` / `delta` / `file` / `check` / `runtime` / `done`

## 失败边界

- 静态检查不通过：逐文件重试，仍不通过则任务失败，不写版本
- 运行检查不通过：带错误重写一轮，仍失败不写版本；磁盘保持原样
- 没有可用浏览器：跳过运行检查，不阻塞生成
- 模型输出被截断：文件解析失败按静态检查失败处理，重试；复杂用例更容易触发
- 断线：任务照常执行，事件留在日志里，重连按序号续传
- 取消：在检查点停下，不写版本、配额全额退还
- 消费者崩溃：存活键过期后由扫描器标记失败并退款；排队任务重新投递
- 重复提交：`Idempotency-Key` 相同返回同一任务；同一应用并发创建任务被应用行锁串行化

## 改动禁区

- 不引入 Agent 框架（D8）：规划、逐文件、检查、修复的顺序由代码控制
- 生成主链路继续用文本协议；工具循环只属于编辑链路（D17）
- 不按提示词内容写断言，生成质量由评测集衡量；代码里只测协议解析与确定性逻辑
- 版本落盘统一走 `VersionService.save`，不要绕过它直接写 `app_version`
- 任务执行只能由后台消费者领取；SSE 接口不得再执行任务
- 配额结算必须经过 `quota_settled` 抢占；重复结算会重复退款
- 生成上下文不带助手消息，也不把历史文件全文塞进提示词
- 改提示词视为行为变更：阶段 6 有固定用例与基线报告，指标下降不合并

## 关键文件

- `TaskController` / `TaskService`：创建任务、幂等、取消、事件订阅
- `TaskQueue` / `TaskWorker` / `TaskRuntime`：Redis Stream 队列、后台消费者、存活与取消标记
- `QuotaService`：预扣、按 token 结算、失败退还
- `GenerationService`：规划、逐文件生成、检查、重试、保存
- `TaskSupport` / `TaskPayload`：生成与编辑共用的任务辅助与参数
- `StaticChecker` / `HtmlScanner`：解析、标签与引用检查
- `PlaywrightRuntimeChecker`：临时草稿与无头浏览器检查
- `VersionService`：版本快照与文件树写入
