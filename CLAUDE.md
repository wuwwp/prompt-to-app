# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概览

OneToAll（一生万物）：用自然语言生成可运行网页应用，支持点选修改、版本回滚与一键部署。Java 后端 + Vue 前端，单仓库；产品与验收标准见 `docs/REQUIREMENTS.md`。项目由个人独立开发：选型按企业主流团队会怎么做，不重复造轮子。

本文件是唯一常驻文档。其余文档按需读，**不要用 `@` 导入**（导入会常驻上下文）；先读下表的「读哪节」，需要时再全文。

## 当前进行中

- 2026-12-06：阶段 5 已完成（D20）；生成体验重做已实现（D21）；§9 的 4 个改动（Vue 修复独立预算、构建诊断归一化、批量写文件、原生工具调用）已实现（D22）；依赖类型可查与循环内 `check` 自检已实现（D23），旅行计划同一用例连跑两次都成功。下一步跑点选修改回归、复杂用例与 10 条测试集。原阶段 6 评测顺延。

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
| `docs/REVIEW.md` | 把改动交给独立审查前 | 输出格式、五条硬规则 |
| `docs/EVALS.md` | 跑评测、看生成质量与成本数据 | 全部 |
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
- 新建应用先对话梳理需求：`POST /api/apps/{id}/discussion` 返回 `discuss` 或 `generate`；确认后的总结存 `app.requirement_brief`，生成任务用它而不是整段聊天
- 模式由一次独立的短路由调用决定（2 页以上、需要图表或功能模块超过 3 个即 Vue），用户不可见、不可覆盖；已有应用沿用原模式
- 静态模式逐文件规划；Vue 不逐文件生成，模型在工具循环里自己读写 `src/`，平台统一做类型检查与构建
- 编辑（点选与文本修改）走模型工具循环；生成主链路仍由代码控制顺序，运行/构建失败后用同一套工具循环修复（最多 2 轮）
- 工具动作走模型的原生工具调用（D22）：平台声明工具 schema、遍历全部 `tool_calls`、执行后以工具结果回传；显式开启并行工具调用，只取一个调用是错的
- 工具集固定为 `plan` / `list_files` / `read_file` / `search` / `replace_in_file` / `write_file` / `write_files` / `check` / `finish`，动作由 `EditActionParser` 校验；不提供删除文件、执行命令、访问网络。声明顺序即契约：`finish` 恒在末位，`check` 在平台具备类型检查能力时紧挨其前，`plan` 只在 Vue 首次生成时声明并排首位（模型按顺序读工具）
- `check` 在整个工程上真跑一次类型检查（Vue 模板的 `npm run typecheck`），把归一化诊断返回给模型；模型写完一批文件应自查，不靠平台在 finish 时兜底
- 第三方 API 的事实靠 `@deps/` 只读命名空间查：`read_file` / `search` / `list_files` 指向已安装依赖的 `.d.ts`，写操作一律拒绝；不在提示词里手抄 API 备忘
- `write_files` 一次最多 20 个文件，单个文件失败只报该文件，不整批丢弃；首次生成优先用批量写，小改用 `replace_in_file`
- 工具只能访问当前应用目录；路径 normalize 后必须仍在根内，拒绝绝对路径、`..`、符号链接逃逸；单文件与总写入有上限
- 编辑预算由 `app.edit.max-steps` / `max-seconds` 控制（默认 12 / 120）；Vue 构建/运行修复用独立预算 `app.vue.repair-steps` / `repair-seconds`（默认 12 / 300），超预算强制结束；任何失败都不写版本，磁盘保持原样
- 工具历史超预算时只截断旧的工具结果，不截断或改写助手的 `tool_calls` 参数（否则违反工具协议）
- `replace_in_file` 的 `search` 必须在目标文件中恰好出现一次；大改由模型判断是否用 `write_file`，平台不设“多少行算大改”
- 编辑保存前只做通用健康检查（解析、构建、页面打开、控制台错误、确实有改动）；不做文字、样式、截图等意图校验，改得对不对由用户判断
- `data-oid` 已删除：生成提示词、检查器、索引、去重和编辑器都不再要求；选择上下文 = CSS 选择器 + 标签 + 当前文字 + 页面路径
- 文本修改也先走讨论接口判断要求是否清楚：清楚才创建生成任务，不清楚继续问；最近一次选择上下文会附到下一轮生成，助手消息不进上下文
- 用户通常只说「改成测试成功」「大一点」这类短句；直接按最直接的理解执行，不要求补充技术细节
- 改文字后搜索旧文字只用于发现直接控制选中元素的脚本；页脚、版权、其它卡片、浏览器标签页标题里的同名文字保持原样
- Vue 产物走同一套工具循环：版本根目录放构建后的 `dist`，源码放 `source/`；模型只改 `source/src/`，构建失败不退回静态
- 运行检查针对内存草稿，失败不写版本；构建/运行失败最多自动修复 2 轮；没有可用浏览器时跳过检查
- 静态检查只保留交付与安全相关项（入口、引用、外链白名单、绝对路径/`..`、空内容、大小、CSS 外链图片、截断）；语法与运行问题交给浏览器
- Vue 构建诊断先归一化成文件、行、列、错误码与说明，按根因去重（最多 20 条）再交给模型；解析不出结构化诊断才退回原始日志尾部
- 静态模式 1–3 个文件；规划结果超过 3 个只取前 3 个，必须含 `index.html`
- 只允许三个已知模型；未知模型启动失败；最大输出 131,072，不做代码截断；降级只由 429/5xx/网络异常触发
- 讨论每轮预扣 3 分，按实际 token 结算/退还，`quota_log.reason=discuss`
- 静态生成使用文本协议（代码块、逐文件）；Vue 生成、编辑与失败修复使用工具循环（D17）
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
- 模型输出格式/产物有问题时先优化提示词：写死输出契约，失败让模型按格式重写一次；不在代码里猜字段或用正则兜底
- 提示词只写契约与目标，不写容易过期的环境事实：第三方 API 长什么样，让模型用 `@deps/` 现查、用 `check` 自检，不要把导出名/属性名手抄成备忘（D23）
- 用户说「审一下」时直接让我执行 `/code-review`（插件源码在 `D:\dsh-plugins\dsh-code-review`）：它起全新上下文的只读子代理审当前 diff，报告写 `.review/`，结论自动回传；不要让主代理自审
- 碰架构不变量、不可逆操作或跨模块的改动，提交前跑 `/code-review`（需要看相对主线时加 `--base`）；打回后修完用同样参数再跑，它只审增量，同一处三轮不过就回头质疑方案
- 审查标准与输出格式以 `docs/REVIEW.md` 为准（插件把它当 guidance 读）；审查者只读、不跑测试，测试由我在对话里跑完再交付
- 方案讨论完后说「审一下方案」时执行 `/review-plan`（不带文件时直接读当前对话，插件源码在 `D:\dsh-plugins\dsh-plan-review`）：报告写 `.review/`，结论自动回传；不要让主代理自审方案
- 确定性逻辑用单元测试驱动；模型交互用固定样例做契约测试；生成质量由评测集衡量，代码中不对模型输出写断言
- 评测与性能对比的数据必须写进 `docs/EVALS.md`：用例、结果、步数、耗时、token、这次改了什么；原始 jsonl 留在 `scripts/eval/.eval/` 不入库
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

## Agent skills

### Issue tracker

本仓库使用 GitHub Issues 跟踪工作。见 `docs/agents/issue-tracker.md`。

### Triage labels

本仓库使用默认的五个分诊标签。见 `docs/agents/triage-labels.md`。

### Domain docs

本仓库采用单一领域上下文。见 `docs/agents/domain.md`。
