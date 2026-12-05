# 生成链路

> 何时读：改生成提示词、规划、静态检查、运行检查、上下文拼装或任务事件时。

## 调用链

```
创建任务（TaskController → TaskService）
  → app 行锁内写入 generation_task，状态 queued
  → 订阅 SSE 的第一个请求领取任务（阶段 1 在订阅线程内执行）
  → 规划：页面结构与文件清单
  → 逐文件生成（流式，CodeProtocol 解析）
  → 静态检查（StaticChecker）
      失败 → 带错误重试，超过上限任务失败
  → 运行检查（PlaywrightRuntimeChecker）
      失败 → 带错误整体重写一轮
  → 通过 → VersionService.save(source=generate)
  → 事件 done；前端刷新预览与对话
```

阶段 1 的执行线程是 `GET /api/tasks/{id}/events` 的订阅线程：第一个订阅者领取任务并开始生成，其它订阅者回放事件日志。浏览器断开即中止；阶段 4 改为后台任务，接口保持不变。

上下文拼装规则：原始需求 + 本次要求 + 最近 3 条用户要求。最近几条只用于理解「再深一点」「刚才那个」这类指代，提示词说明当前文件才是最新状态；助手消息不进上下文。逐文件调用只给「需求 + 目标文件上一版全文 + 本轮已生成的其它文件」，旧文件只出现名字。

## 状态与数据

- `generation_task`：`status` 取 `queued` / `running` / `succeeded` / `failed`；`payload` 存任务参数；token 与 cost 按调用累计
- `app_version`：每次成功生成一条全量快照，`source=generate`；版本行永不删除，被重试放弃的标 `abandoned=1`
- `app_file`：只保存当前文件树，保存时按 `(app_id, path)` + `hash` 增量写
- `chat_message.version_no`：绑定这条消息产出的版本；重试与回滚靠它定位
- SSE：事件写 Redis 列表，客户端按序号回放；`plan` / `delta` / `file` / `check` / `runtime` / `done`

## 失败边界

- 静态检查不通过：逐文件重试，仍不通过则任务失败，不写版本
- 运行检查不通过：带错误重写一轮，仍失败不写版本；磁盘保持原样
- 没有可用浏览器：跳过运行检查，不阻塞生成
- 模型输出被截断：文件解析失败按静态检查失败处理，重试；复杂用例更容易触发
- 断线：任务中止（阶段 1 限制），不产生半成品版本
- 重复提交：`Idempotency-Key` 相同返回同一任务；同一应用并发创建任务被应用行锁串行化

## 改动禁区

- 不引入 Agent 框架（D8）：规划、逐文件、检查、修复的顺序由代码控制
- 生成主链路继续用文本协议；工具循环只属于编辑链路（D17）
- 不按提示词内容写断言，生成质量由评测集衡量；代码里只测协议解析与确定性逻辑
- 版本落盘统一走 `VersionService.save`，不要绕过它直接写 `app_version`
- 生成上下文不带助手消息，也不把历史文件全文塞进提示词
- 改提示词视为行为变更：阶段 6 有固定用例与基线报告，指标下降不合并

## 关键文件

- `TaskController` / `TaskService`：创建任务、幂等、事件订阅
- `GenerationService`：规划、逐文件生成、检查、重试、保存
- `TaskSupport` / `TaskPayload`：生成与编辑共用的任务辅助与参数
- `StaticChecker` / `HtmlScanner`：解析、标签与引用检查
- `PlaywrightRuntimeChecker`：临时草稿与无头浏览器检查
- `VersionService`：版本快照与文件树写入
