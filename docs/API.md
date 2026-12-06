# 接口约定

- 基础路径 `/api`，请求与响应均为 JSON
- 鉴权：JWT 放在 HttpOnly Cookie 中，SSE 用 `EventSource` 时自动携带；脚本与测试可用 `Authorization: Bearer <token>`
- 时间格式 ISO-8601，金额单位为元，分页游标为不透明字符串

## 鉴权

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/register` | `{account, password, nickname}` |
| POST | `/api/auth/login` | 成功返回 `Set-Cookie` 与用户信息 |
| POST | `/api/auth/logout` | 清 Cookie，令牌加入黑名单 |
| GET | `/api/auth/me` | 当前用户；未登录返回 401 |

## 应用

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/apps?cursor=&size=20` | 我的应用，游标分页 |
| POST | `/api/apps` | `{name, initPrompt, genType?}`，返回应用；生成任务另建 |
| GET | `/api/apps/{id}` | 应用详情 |
| PATCH | `/api/apps/{id}` | 改 `name`、`description` |
| DELETE | `/api/apps/{id}` | 软删除 |
| GET | `/api/apps/{id}/files` | 当前文件树（路径、字节数） |
| GET | `/api/apps/{id}/messages?cursor=&size=20` | 对话历史，按 `id` 游标 |
| POST | `/api/apps/{id}/discussion` | 一轮需求梳理：`{message}`，返回 `{reply, action, instruction, messageId, replyMessageId}` |
| GET | `/api/apps/{id}/versions` | 版本列表，按版本号倒序 |
| GET | `/api/apps/{id}/preview` | 最新版本的预览地址；没有版本返回 404 |

## 版本

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/apps/{id}/versions` | 版本列表（最近 50 个），含 `source` 与 `sourceVersionNo` |
| GET | `/api/apps/{id}/versions/{versionNo}/diff?base=` | 行级对比，`base` 缺省为上一个版本 |
| POST | `/api/apps/{id}/versions/{versionNo}/rollback` | 生成一个新版本，内容取自目标版本 |
| GET | `/api/apps/{id}/versions/{versionNo}/download` | 下载纯净源码 ZIP（不含编辑脚本、依赖与构建产物） |

- `diff` 返回 `{versionNo, baseVersionNo, files:[{path, status, added, removed, truncated, lines:[{type, text}]}]}`，`status` 为 `added / removed / modified`，只包含有变化的文件；含义是「`baseVersionNo` 的内容变成 `versionNo` 的内容」；`base` 与目标相同返回 400 `SAME_VERSION`，`base` 不存在返回 404
- 回滚不改当前版本号：读取历史快照，按当前最大版本号 +1 生成新版本，`source=rollback`，`sourceVersionNo` 记录回滚来源；回滚到当前最新版本返回 409 `ALREADY_CURRENT`；回滚到已作废版本返回 409 `VERSION_ABANDONED`；旧版本与已部署内容不受影响
- 版本列表只返回有效版本（`abandoned=0`）；被重试放弃的版本保留在库里（部署与审计仍可引用），但不再展示，直接按版本号回滚会返回 409 `VERSION_ABANDONED`
- 回滚同时删除目标版本之后的聊天记录，并写一条「已回滚到 vN」的助手消息，让对话与当前代码保持一致

## 任务

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/apps/{id}/tasks` | 创建任务，返回 202 与 `taskId` |
| GET | `/api/tasks/{taskId}` | 任务状态、进度、token、成本、步数与修复轮数 |
| POST | `/api/tasks/{taskId}/cancel` | 取消排队或执行中的任务 |
| GET | `/api/tasks/{taskId}/events` | SSE 订阅任务事件 |
| GET | `/api/apps/{id}/tasks/active` | 该应用未结束的任务，没有时 `data=null` |
| GET | `/api/apps/{id}/tasks?cursor=&size=` | 任务历史，按 id 倒序游标分页 |

创建任务请求：

```json
{
  "type": "generate | edit",
  "instruction": "把标题改成红色",
  "selector": "body > div.card > h2.title",
  "tag": "h2",
  "text": "林知远",
  "pagePath": "/index.html",
  "versionId": 12,
  "discussionMessageId": 88
}
```

- `action=generate` 表示模型判断需求已经清楚；前端用 `instruction`（这几轮讨论后的最终要求，避免只传最后一句“确认”）和 `messageId` 创建任务（传 `discussionMessageId`），不会重复写一条用户消息。新建应用的第一版以确认后的 `requirement_brief` 为准
- 讨论按轮预扣 3 分，按实际 token 结算/退还；`quota_log.reason=discuss`
- `type=generate` 使用应用的 `requirement_brief`、`initPrompt` 或新的 `instruction`
- `type=edit` 必须带 `selector`，`instruction` 为修改要求；`tag`、`text`、`pagePath` 用于选择器失效时辅助定位
- `retryMessageId`：编辑并重新发送任意一条产出版本的用户消息。**发送时立即删除**这条消息及其之后的对话，用 `instruction` 从这条消息之前最近的有效版本重新生成；成功后把 `[这条消息的版本, 新版本)` 区间的版本标记为已作废，失败时版本保持原样、仍可回滚
- 客户端发送 `Idempotency-Key`，相同 key 返回同一任务，不重复扣费；key 属于其它用户或应用时返回 409 `IDEMPOTENCY_CONFLICT`
- 同一应用同时只允许一个未结束的任务，冲突返回 409 `TASK_IN_PROGRESS`
- 任务提交后与本地消息表同事务落库，由转发员发到 RabbitMQ 并交给后台消费者；创建后不订阅事件也会跑完，关闭页面不影响结果
- `GET /events` 只回放并跟随事件日志，不执行任务；带 `Last-Event-ID` 从该序号之后继续
- 取消排队任务立即生效；取消执行中的任务写入取消标记，执行方在下一个检查点停下（模型调用与浏览器检查本身不可中断），不保存版本、配额全额退还
- 重新打开工作台时先查 `tasks/active`，有未结束任务就把它的事件接上

## SSE 事件

```
event: plan
id: 1
data: {"files":[{"path":"index.html","role":"页面结构"}]}

event: delta
id: 12
data: {"scope":"index.html","text":"<!doctype html>"}

event: file
id: 180
data: {"path":"index.html","bytes":1420}

event: check
id: 260
data: {"passed":false,"errors":["index.html 未通过解析检查"]}

event: runtime
id: 280
data: {"status":"failed","errors":["控制台：Uncaught TypeError"],"reason":""}

event: done
id: 300
data: {"taskId":42,"versionId":7,"versionNo":3,"previewUrl":"http://host:8081/preview/12/latest/<token>/","fileCount":3,"changedFiles":["index.html"],"promptTokens":3080,"completionTokens":2149}
```

- 事件顺序：`plan` → `delta` / `file`（逐文件）→ `check` → `runtime` → `done`；任一环节失败发 `error` 后结束
- `type=edit` 没有 `plan` / `delta` 事件；工具循环只通过任务进度体现，前端显示“正在修改/检查/保存”等平台状态，不暴露工具名、文件名与行号；`done.changedFiles` 列出本次实际改动的文件；`file` 事件在检查通过后才发
- `runtime`：用无头浏览器打开临时预览后的结果，`status` 为 `passed / failed / skipped`；`skipped` 时 `reason` 说明原因。失败后可能再出现一轮 `check → runtime`（自动修复）
- `delta.scope` 为 `plan` 或文件路径，前端用于实时展示模型输出；不参与回放逻辑的消费方可忽略
- 每 15 秒发送一次 `: ping` 心跳注释行
- 断线重连携带 `Last-Event-ID`，服务端从任务日志回放；任务已结束但没有终态事件时补发 `error`
- `error` 事件：`{"code":"...","message":"..."}`，与任务失败状态一致

## 部署

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/apps/{id}/deploy` | `{versionId}`，把该版本设为当前发布，返回固定地址 |
| GET | `/api/apps/{id}/deploys` | 最近 20 次发布，倒序；只有当前发布带 `url` |
| POST | `/api/apps/{id}/offline` | 下线当前发布，地址返回 410；发布记录保留 |

```json
{
  "id": 8,
  "versionId": 42,
  "versionNo": 6,
  "createdAt": "2026-12-03T21:10:00",
  "current": true,
  "url": "http://127.0.0.1:8081/apps/k3m9x2q7ab1c/"
}
```

- 地址按应用固定：`http://{host}:8081/apps/{app.deploy_key}/`；重新发布后地址不变，内容切换为新版本
- `app.deploy_key` 首次发布时生成、之后不变；`app.current_deploy_id` 指向当前发布。切换是一次数据库更新，访问方只会看到完整的旧版或完整的新版
- 稳态只保留当前发布的目录，切换成功后删除上一版目录；发布记录全留。重新发布很便宜，不提供独立的“发布回滚”；要切回旧版，先在版本列表回滚版本，再发布
- 下线把 `current_deploy_id` 置空，地址返回 410；重新发布即可恢复
- 已作废的版本不能发布，返回 409 `VERSION_ABANDONED`；版本不属于该应用返回 404
- 部署地址与平台不同源，不需要令牌，页面内资源用相对路径；不注入编辑脚本
- 预览地址：`http://{host}:8081/preview/{appId}/{versionNo}/{token}/`，`token` 由服务端签名，默认 2 小时有效
- 跟随最新版本：`/preview/{appId}/latest/{token}/`，地址不变，编辑产生新版本后自动展示新内容；`/api/apps/{id}/preview` 与生成完成事件都返回这一形式
- 编辑模式：在上面的地址后加 `?edit=1`，HTML 会被注入点选脚本 `/editor.js`；不带参数时返回纯净副本。部署地址不注入脚本
- 下载：`GET /api/apps/{id}/versions/{versionNo}/download` 返回 ZIP，文件名 `{应用名}-v{版本号}.zip`；只包含生成的文件，排除 `editor.js`、`.env`、`node_modules/`、`dist/`、`build/`

## 配额

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/quota/me` | 余额、每日上限、今日已用、积分换算与预扣值 |

```json
{
  "balance": 486,
  "dailyLimit": 20,
  "dailyUsed": 2,
  "tokensPerPoint": 1000,
  "generateReserve": 30,
  "editReserve": 20
}
```

- 创建任务时预扣：生成 30 分、修改 20 分；余额不足或今日次数用完返回 429 `QUOTA_EXCEEDED`
- 成功按实际 token 结算：1 积分 = 1000 token，向上取整，多退少补
- 失败或取消全额退还预扣，并把当日次数减回去；配额变动逐条写 `quota_log`
- 扣减是一条带 `balance >= ?` 条件的 `update`，并发提交不会把余额扣成负数

## 管理

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/admin/users?cursor=&size=20` | 用户列表，游标分页 |
| GET | `/api/admin/metrics?days=7` | 近 N 天（1–30）的任务量、成功率、耗时、token 与成本 |

`metrics` 返回按天明细与汇总：

```json
{
  "days": [{
    "date": "2026-12-06",
    "total": 12, "finished": 11, "succeeded": 10, "failed": 1, "canceled": 0,
    "refunds": 1, "successRate": 90.9, "avgDurationMs": 21500,
    "promptTokens": 54321, "completionTokens": 32109, "tokens": 86430,
    "cost": 0.118
  }],
  "summary": { "...": "字段同上，值为所选日期范围的合计" },
  "pricing": { "inputPricePer1k": 0.001, "outputPricePer1k": 0.002 }
}
```

- 成功率以已结束任务（成功 + 失败 + 取消）为分母；仍排队或执行中的只计入 `total`
- 成本是 token × 配置单价的估算值，单价单位为元 / 千 token
- 只有 `ADMIN` 角色可访问，其它角色返回 403

## 错误

```json
{ "code": "APP_NOT_FOUND", "message": "应用不存在", "requestId": "..." }
```

- 400 参数错误，401 未登录，403 无权限，404 不存在，409 状态冲突，429 限流或配额不足，500 服务端错误
- 配额不足返回 429，`code=QUOTA_EXCEEDED`
- 频率超限返回 429，`code=RATE_LIMITED`，响应头 `Retry-After` 为建议等待的秒数，`X-RateLimit-Group` 标明接口组（`task` / `discuss` / `publish` / `auth`）；窗口过后自动恢复
- 输入过长返回 400 `INPUT_TOO_LONG`；平台不做注入词表匹配，用户文本一律按页面需求（数据）交给模型，注入不会获得系统提示或越权能力

## 运维指标

- 管理端口默认 `127.0.0.1:8124`，只对 Prometheus 等本机/内网抓取开放；业务端口 8123 不暴露指标
- `GET /actuator/prometheus` 输出 `onetoall_task_submitted_total`、`onetoall_task_finished_total`、`onetoall_task_duration_seconds`、`onetoall_task_tokens_total`、`onetoall_task_queue_depth`、`onetoall_outbox_pending`、`onetoall_rate_limit_rejected_total`、`onetoall_input_blocked_total`
- 标签只包含模型、任务类型、状态、接口组等低基数维度
