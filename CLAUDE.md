# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概览

OneToAll（一生万物）：用自然语言生成可运行网页应用，支持点选修改、版本回滚与一键部署。Java 后端 + Vue 前端，单仓库；产品与验收标准见 `docs/REQUIREMENTS.md`。项目由个人独立开发：选型按企业主流团队会怎么做，不重复造轮子。

本文件是唯一常驻文档。其余文档按需读，**不要用 `@` 导入**（导入会常驻上下文）；先读下表的「读哪节」，需要时再全文。

## 当前进行中

- 2026-12-06：阶段 5 已完成（D20）。下一步按 `docs/PLAN-generation-rework.md` 实现生成体验重做：对话式需求梳理、静态/Vue 双模式、模型参数与修复流程。原阶段 6 评测顺延。

## 文档地图

| 文档 | 什么时候读 | 读哪节 |
|---|---|---|
| `docs/STATUS.md` | 开工前 | 「当前」 |
| `docs/PLAN-generation-rework.md` | 做生成体验重做前 | 全部 |
| `docs/modules/GENERATION.md` | 改生成、静态/运行检查、上下文 | 调用链、改动禁区 |
| `docs/modules/EDITING.md` | 改点选、编辑提示词、工具循环 | 全部 |
| `docs/modules/PUBLISHING.md` | 改预览、签名令牌、发布、下载 | 全部 |
| `docs/ARCHITECTURE.md` | 需要全局视图或数据模型 | 核心设计、数据模型 |
| `docs/DECISIONS.md` | 要推翻已有设计 | 「按模块查」→ 对应 D 编号 |
| `docs/REQUIREMENTS.md` | 验收、确认范围 | 对应 R 条目、§3 不做 |
| `docs/ROADMAP.md` | 排期、看阶段目标 | 当前阶段 |
| `docs/ENGINEERING_LOG.md` | 排查历史问题 | 「按模块查」→ 对应 P 编号 |
| `docs/PERFORMANCE.md` | 做性能改动 | 对应行 |
| `docs/TECH_STACK.md` | 加依赖、换版本 | 一览、升级注意 |
| `docs/API.md` / `docs/DATABASE.md` | 改接口或表 | 对应节 |
| `docs/DESIGN.md` | 改前端界面 | 全部 |
| `docs/internal/env.md` | 环境、端口与凭据 | 全部（不入库） |

## 架构不变量

这些约定读代码不一定看得出来，改动时保持：

- 平台在 80 端口；预览与已部署应用固定在 8081 独立源
- 预览地址带 HMAC 签名令牌，默认 2 小时有效；页面内资源必须用相对路径，令牌随路径带到子资源
- 预览地址支持 `/preview/{appId}/latest/{token}/` 跟随最新版本；平台返回的预览地址一律用这一形式
- 是否注入编辑脚本只看 URL：`?edit=1` 由 `PreviewEditor` 给 HTML 加 `/editor.js`，查看模式原样返回；下载与部署的产物保持纯净，注入逻辑只允许放在 `PreviewEditor`
- `app_file` 按 `(app_id, path)` + `hash` 增量写入：新增插入、变化更新、消失删除，不得整体删插
- 发布地址按应用固定：`app.deploy_key` 首次发布生成后不变，`app.current_deploy_id` 指向当前发布；访问路径 `/apps/{app.deploy_key}/` 由 8081 提供
- 发布先写完整新目录，再用一次数据库更新切换当前发布；切换成功后删上一版目录，稳态只留当前；下线把当前发布置空并返回 410
- 源码 ZIP 只含生成的文件：排除 `editor.js`、`.env`、`node_modules/`、`dist/`、`build/`
- 版本 `source` 取 `generate` / `edit` / `rollback`，落盘统一走 `VersionService.save`
- 生成上下文 = 原始需求 + 本次要求 + 最近 3 条用户要求；历史只用于理解指代，当前文件是唯一事实来源
- `chat_message.version_no` 绑定产出版本；回滚删除目标版本之后的对话，重试成功后删除被重试版本的对话并从它之前**有效**版本生成（`payload.baseVersionNo` / `abandonVersionNo`）
- 重试把被放弃的版本置 `abandoned=1`：从版本列表隐藏、不可回滚，数据保留；回滚不产生作废，版本行永不删除
- 编辑（点选与文本修改）走模型工具循环（列目录、读文件、搜索、替换、整文件写入、完成）；生成仍走固定链路
- 工具集固定为 `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络
- 工具只能访问当前应用目录；路径 normalize 后必须仍在根内，拒绝绝对路径、`..`、符号链接逃逸；单文件与总写入有上限
- 编辑预算由 `app.edit.max-steps` / `max-seconds` 控制（默认 12 / 120），超预算强制结束；任何失败都不写版本，磁盘保持原样
- `replace_in_file` 的 `search` 必须在目标文件中恰好出现一次；大改由模型判断是否用 `write_file`，平台不设“多少行算大改”
- 编辑保存前只做通用健康检查（解析、构建、页面打开、控制台错误、确实有改动）；不做文字、样式、截图等意图校验，改得对不对由用户判断
- `data-oid` 已删除：生成提示词、检查器、索引、去重和编辑器都不再要求；选择上下文 = CSS 选择器 + 标签 + 当前文字 + 页面路径
- 点选修改走工具循环；文本修改仍走整树生成，尚未统一；最近一次选择上下文会附到下一轮生成，助手消息不进上下文
- 用户通常只说「改成测试成功」「大一点」这类短句；直接按最直接的理解执行，不要求补充技术细节
- 改文字后搜索旧文字只用于发现直接控制选中元素的脚本；页脚、版权、其它卡片、浏览器标签页标题里的同名文字保持原样
- Vue 产物（2026-12-06 起作为中等/复杂应用的正式模式，待实现）也走同一套工具循环；方案见 `docs/PLAN-generation-rework.md`
- 运行检查针对内存草稿，失败不写版本；最多自动修复 1 轮；没有可用浏览器时跳过检查
- 生成主链路使用文本协议（代码块、逐文件）；编辑主链路使用工具循环（D17）
- 产物是文件树 + 全量版本快照；回滚生成新版本
- 任务创建只落库、预扣配额、**同事务**写 `outbox_message`；转发员确认 broker 收到后才标记 sent，不得在事务外直接发 RabbitMQ
- 任务执行只属于 RabbitMQ 消费者（`TaskConsumer`，手动 ACK、prefetch 1、并发 2）；SSE 接口只回放并跟随事件，不得执行任务
- SSE 事件 seq 从 1 连续递增并写入 Redis（保留 1 天）；重连带 `Last-Event-ID`，断线不影响任务
- 取消排队任务直接生效；取消运行中任务写 `task:cancel:{id}`，执行方在规划后、每个文件前、保存前检查，命中则不写版本
- 消息至少一次投递：消费端必须手动 ACK，重复消息靠 `queued → running` 条件更新挡住；失败 nack 进 TTL 重试队列，重试 3 次仍失败时先标记任务失败并退款，再把消息停到死信队列（保留 7 天，不再消费）
- 消费者崩溃：未 ACK 的消息由 RabbitMQ 重投；`task:alive:{id}`（60 秒过期）与定期扫描（失联 15 秒、排队与结算 60 秒）负责把失联的运行中任务标记失败并退款
- 扫描器只做三件事：失联任务失败、排队超过 30 分钟失败、漏结算的任务补结算；不重投、不认领
- 配额：创建任务时预扣（生成 30 / 修改 20），成功按 1 积分 / 1000 token 结算、多退少补，失败或取消全额退还；扣减必须用带 `balance >= ?` 条件的单条 `update`，结算必须先用 `quota_settled` 抢占，否则会重复退款
- 指标标签只用低基数维度（模型、任务类型、状态、接口组）；用户与应用维度查任务表，禁止把 id 放进 Prometheus 标签；管理端口 8124 只绑本机
- 限流用 Redis 滑动窗口，按用户 + 接口组计数（未登录按 IP）；超限返回 429 + `Retry-After`；Redis 不可用时放行并记日志，成本由配额兜底；SSE 与预览不参与限流
- 输入防护不靠词表/正则识别注入：模型无命令/网络/数据库权限、编辑工具锁在应用目录、提示词不含密钥；用户文本用 `<user_requirement>` / `<user_instruction>` 标签声明为数据；只保留长度上限，不维护敏感词规则
- 业务看板与评测报告都以 `generation_task` 为数据源；看板成功率以已结束任务为分母，成本按配置单价 × token 估算
- RabbitMQ 不可用时任务停在排队，broker 恢复后由 outbox 转发员自动补发；任务与消息以 MySQL 为准
- Redis 承担事件日志、存活与取消标记；不可用时正在执行的任务会因写事件或心跳失败而中止，等 RabbitMQ 重投/扫描器收尾

## 约定

- 个人项目，直接在 `main` 提交；跨多天的较大改动用短分支 `feat/<主题>`，合并前测试通过
- 后端监听 `127.0.0.1:8123`，由 Nginx 对外
- 确定性逻辑用单元测试驱动；模型交互用固定样例做契约测试；生成质量由评测集衡量，代码中不对模型输出写断言
- 模型调用返回额度不足或欠费错误时，立即告知用户
- 默认模型 `qwen3.8-flash`（`ONETOALL_AI_MODEL` 可换），请求固定带 `enable_thinking=false`，思考 token 也计费且生成代码用不上

## 验证命令

```bash
cd backend && mvn test          # 单元测试
cd frontend && npm run build    # 类型检查与打包
cd backend && bash run-local.sh # 启动后端，完整运行说明见 README.md
```

## 文档维护

- 功能、接口、表结构、部署变化后同步对应文档：模块文档只写现状，历史与踩坑进 `ENGINEERING_LOG.md`
- 阶段结束：勾选 `REQUIREMENTS.md` §4、更新 `ROADMAP.md`、在 `STATUS.md` 写交接、追加 `ENGINEERING_LOG.md`；完成后提示用户执行 `/compact`
- 非显而易见的问题按「现象 → 原因 → 方案 → 验证」进 `ENGINEERING_LOG.md`；性能优化写 `PERFORMANCE.md`；被纠正后把可复用的规则补进本文件，失效的规则删掉
