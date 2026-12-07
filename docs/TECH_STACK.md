# 技术栈

> 低频文档：加依赖、换版本或需要回顾时读。版本以 `backend/pom.xml`、`frontend/package.json` 为准。

## 一览

| 层 | 选型 | 版本 | 用途 |
|---|---|---|---|
| 语言 | JDK | 21 LTS | 后端运行时 |
| 框架 | Spring Boot | 4.2.0 | Web、配置、任务 |
| 安全 | Spring Security + JJWT | 7 / 0.12.x | 鉴权、角色、令牌 |
| AI | Spring AI（OpenAI 兼容） | 2.1.0 | 模型调用、流式 |
| ORM | MyBatis-Plus | 3.5.18 | 显式 SQL、增量写文件树 |
| 迁移 | Flyway | V1–V10 | 表结构与初始数据 |
| 数据库 | MySQL | 8.4 | 业务数据 |
| 消息队列 | RabbitMQ + Spring AMQP | 4 / 4.2 | 后台任务、重试与死信 |
| 缓存 | Redis | 7 | SSE 事件、存活与取消标记、令牌黑名单、限流计数 |
| 观测 | Spring Boot Actuator + Micrometer + Prometheus | — | 指标端点、JVM 与业务指标 |
| 看板 | 平台管理页 + 可选 Grafana | — | 业务近 7 天数据；运维大盘 |
| 浏览器检查 | Playwright | — | 运行检查，默认用本机 Edge |
| 前端 | Vue + TypeScript | 3.5 / 6.0 | 工作台 |
| 构建 | Vite | 8 | 开发服务器与打包 |
| UI | Arco Design Vue | 2.59 | 组件库（全量引入） |
| 状态/路由 | Pinia / vue-router | 4 / 5 | 会话与页面 |
| 反向代理 | Nginx | — | 80 → 8123，TLS |
| 对象存储 | 阿里云 OSS | — | 备份与源码包（部署用） |

### 生成产物技术栈（2026-12-06 方案，待实现）

| 依赖 | 版本 | 用途 |
|---|---|---|
| Node.js | 22 LTS | Vue 模板构建运行时 |
| vue | 3.5.47 | Vue 产物框架 |
| vue-router | 4.6.5 | 多页面路由 |
| @arco-design/web-vue | 2.59.0 | Vue 产物组件库 |
| echarts | 6.1.0 | 图表；5.6.0 有 XSS 漏洞，禁用 |
| vite | 8.4.1 | 构建，模板自带 |
| @vitejs/plugin-vue | 6.1.1 | 构建，模板自带 |
| typescript | 6.0.3 | Vue 模式类型检查；7.0.2 与 vue-tsc 3.4.0 不兼容 |
| vue-tsc | 3.4.0 | 执行类型检查：`npm run typecheck`（循环内 `check` 用）与 `npm run build` 都走它 |

- 依赖预装在服务器固定模板目录（`backend/vue-template`，部署前跑 `setup.sh`），生成时禁止安装新包、禁止修改构建配置。
- 模式由独立短路由调用决定；静态模式逐文件生成 JavaScript，Vue 模式由模型在工具循环里自己写 `src/`，平台随后跑 `vue-tsc --noEmit` + `vite build`，把归一化后的诊断交回修复。提示词只给正向依赖清单，不写负向名单、不给写法示例。
- 模板暴露两个脚本：`typecheck`（`vue-tsc --noEmit`，循环内 `check` 工具用，约 11 秒）与 `build`（`npm run typecheck && vite build`，类型检查命令只在 `typecheck` 定义一次）。第三方包的导出名与字段不写进提示词，模型通过 `@deps/` 查 `node_modules` 里的 `.d.ts`（D23）。
- 预览与发布用构建后的 `dist`（相对路径），源码保存在版本的 `source/` 下供编辑与下载。
- 详细方案见 [PLAN-generation-rework.md](PLAN-generation-rework.md)。

## 选型理由

**Spring AI，而不是直接写 HTTP 客户端。** 项目用 OpenAI 兼容接口接百炼，Spring AI 提供统一的 `ChatClient`、流式与 token 用量，切换模型只改配置。代价是封装层出问题时排查链路更长；`ModelGateway` 把调用收敛在一处，必要时可换成直接 `RestClient`。

**MyBatis-Plus，而不是 JPA。** 文件树保存需要 `app_file` 按 `(app_id, path)` + `hash` 做新增/更新/删除的增量写入，显式 SQL 更直接；版本快照是 JSON 大字段，也不需要实体关系映射。代价是手写 SQL 多，表结构变更要同时改 Flyway 与实体。

**RabbitMQ 做任务队列，而不是 Redis Stream 或 Kafka。** 任务是工作队列语义：一条一确认、失败重投、死信兜底，RabbitMQ 原生支持；Kafka 按位点消费，重试与死信要自己搭。投递可靠性用本地消息表（outbox）：任务与消息同事务落库，转发员确认 broker 收到后才标记发送，至少一次投递，消费端用任务状态机做幂等。选型对比见 `DECISIONS.md` D19。

**Redis 的四种用途。** SSE 事件日志（`LRANGE` 回放）、长任务的存活与取消标记（短 TTL 键）、JWT 令牌黑名单、按用户 + 接口组的滑动窗口限流。它不再承担排队职责。

**指标分两层，不用一套工具回答所有问题。** Prometheus 负责运维视角：任务吞吐、耗时分位、队列与 outbox 积压、JVM；业务看板直接查 `generation_task`，回答成功率与成本，和评测报告同源。标签只放模型、任务类型、状态、接口组，避免用户/应用 id 造成时间序列膨胀（D20）。

**静态多文件做简单应用，Vue 工程做中等和复杂应用。** 静态产物是 HTML / CSS / JS，可直接预览、下载、部署；Vue 走固定模板和构建，产物仍是静态 `dist`。模型负责判断模式，用户不可见；方案见 [PLAN-generation-rework.md](PLAN-generation-rework.md)。

**预览与部署放在 8081 独立源。** 生成代码不能读平台 Cookie；同一套签名令牌、相对路径与注入规则只实现一次（详见 `modules/PUBLISHING.md`）。

**Arco Design Vue。** 工作台大量使用表单、表格、弹窗、抽屉，Arco 覆盖完整且中文文档齐全；全量引入换来开发速度，代价是前端包体偏大。

## 模型服务

- 默认 `qwen3.8-flash`，走 DashScope 的 OpenAI 兼容接口；`ONETOALL_AI_MODEL` 指定主模型
- 只允许 `qwen3.8-flash`、`qwen3.7-plus`、`qwen3.7-flash` 三个已知模型，最大输出 131,072；主模型 429/5xx/网络异常时按固定链降级，欠费/鉴权错误不降级，全部不可用返回错误；配置里出现未知模型启动失败
- 思考强度按阶段配置：讨论 medium、计划 low、生成 none、修复 medium；生成阶段关闭思考，其余用 `reasoning_effort`，不同时传 `thinking_budget`
- 截断以模型返回的 `finish_reason` 判断，只用于提示“达到上限，请精简或拆分”，代码不主动截断
- 生成主链路用文本协议流式输出；编辑主链路用原生工具调用（D22），平台执行工具并回传结果；Vue 修复有独立预算

## 关键配置

| 配置 | 默认 | 说明 |
|---|---|---|
| `ONETOALL_AI_MODEL` | `qwen3.8-flash` | 主模型名，必须在已知模型里 |
| `ONETOALL_AI_MODELS` | 三个已知模型 | 固定降级链；主模型排最前，列表里可以不再重复 |
| `ONETOALL_AI_MAX_TOKENS` | 131072 | 所有模型的最大输出 |
| `ONETOALL_AI_BASE_URL` | 百炼兼容地址 | OpenAI 兼容端点 |
| `app.edit.max-steps` | 12 | 编辑/修复工具循环步数上限 |
| `app.edit.max-seconds` | 120 | 每轮工具循环总时长上限 |
| `app.edit.max-read-chars` / `max-write-chars` | 40000 / 200000 | 读写文件大小上限 |
| `app.edit.max-observation-chars` / `max-transcript-chars` | 20000 / 24000 | 观察结果与对话记录上限 |
| `ONETOALL_RUNTIME_CHECK` | `true` | 是否做浏览器运行检查 |
| `ONETOALL_RUNTIME_RETRIES` | 2 | 构建/运行失败后的修复轮数 |
| `ONETOALL_VUE_TEMPLATE_DIR` | `./vue-template` | Vue 固定模板目录 |
| `ONETOALL_VUE_ENABLED` | `true` | Vue 产物开关 |
| `ONETOALL_VUE_GENERATION_STEPS` / `_SECONDS` | 24 / 600 | Vue 首次生成工具循环预算 |
| `ONETOALL_VUE_REPAIR_STEPS` / `_SECONDS` | 12 / 300 | Vue 构建与运行修复的工具循环预算 |
| `ONETOALL_BROWSER_CHANNEL` | `msedge` | 运行检查使用的浏览器 |
| `ONETOALL_DEPLOY_ROOT` | `backend/data/deploy` | 发布目录 |
| `ONETOALL_RATE_TASK_LIMIT` | 10 次 / 60 秒 | 任务提交限流 |
| `ONETOALL_RATE_PUBLISH_LIMIT` | 5 次 / 60 秒 | 发布限流 |
| `ONETOALL_RATE_AUTH_LIMIT` | 10 次 / 60 秒 | 登录/注册限流（按 IP） |
| `ONETOALL_INPUT_MAX_CHARS` | 4000 | 单条用户文本上限 |
| `ONETOALL_PRICE_INPUT_PER_1K` / `_OUTPUT_` | 0.001 / 0.002 元 | 看板成本估算单价 |
| 后端 / 管理 / 前端 / 预览端口 | 8123 / 8124 / 5173 / 8081 | 开发环境 |

## 升级注意

- Spring Boot 4 把 Jackson 与 Flyway 拆成独立模块，升级时 starter 与包名会变（见 `ENGINEERING_LOG.md` P10）
- MyBatis-Plus 需要 `spring-boot4` 变体的 starter，普通 starter 不兼容
- Vite 8 要求 Node 22；前端类型检查用 `vue-tsc`
- JDK 21 是编译与运行基线，不用预览特性
