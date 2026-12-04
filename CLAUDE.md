# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概览

OneToAll（一生万物）：用自然语言生成可运行网页应用，支持点选修改、版本回滚与一键部署。Java 后端 + Vue 前端，单仓库。

## 先读

- 开工前读 @docs/STATUS.md（当前阶段、交接记录、下一步）
- 改设计前读 @docs/DECISIONS.md（已做过的取舍与代价，不要重复推翻）
- 实现前读 @docs/ARCHITECTURE.md（功能、技术栈、数据模型、部署）
- 需求与验收标准见 @docs/REQUIREMENTS.md（R1–R27、N1–N7）
- 接口约定见 @docs/API.md，表结构见 @docs/DATABASE.md
- 排期看 @docs/ROADMAP.md（七个阶段，按顺序推进，每阶段结束可演示）
- 排查历史问题看 @docs/ENGINEERING_LOG.md，性能前后数字看 @docs/PERFORMANCE.md
- 本地虚拟机、端口与凭据见 `docs/internal/env.md`；`docs/internal/` 由 .gitignore 排除

## 文档维护

- 所有文档和本文件由 AI 主动维护：功能、接口、表结构、部署变化后同步更新
- 阶段完成时按 @docs/STATUS.md 的检查清单执行：勾选 REQUIREMENTS §4、更新 ROADMAP、追加 ENGINEERING_LOG、写交接记录；完成后提示用户执行 `/compact`
- 公开文档面向使用者与开发者，描述项目本身；参考来源写在内部笔记里
- 解决非显而易见的问题后，按「现象 → 原因 → 方案 → 验证」追加到 ENGINEERING_LOG
- 性能优化必须把前后数字写入 `docs/PERFORMANCE.md`：结构性指标（事件数、查询数、扫描次数）优先，耗时指标注明测试环境与口径
- 被纠正后，把可复用的规则补进本文件；某条规则已不能防止错误时删掉它
- 提交前用 `git status` 确认只包含公开文档与代码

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
- patch 失败时，磁盘文件保持原样；点选修改的片段非法、静态检查或运行检查不通过，都不写版本
- 点选修改里模型只返回新的元素源码与样式规则内容，偏移量一律由平台索引（`DataOidIndex`）决定，不接受模型给的位置
- 生成要求 `<body>` 带 `data-oid`（页面背景可点选），由 `StaticChecker.checkRoot` 在生成链路检查；历史产物不追溯，修改其它元素时也不因缺它而失败
- 片段替换的范围是：目标 HTML 元素 + 已提供的 CSS 规则 + 给出的脚本文件（模型返回 `oldContent → newContent`，原文必须在该文件恰好出现一次）；不支持新增文件与新增样式规则
- 编辑时 `ScriptContext` 先按 oid 扫描引用该元素的脚本；一个都没有时退回全部 `.js`。脚本按引用点截窗，单文件最多 4KB，不发送整份文件。脚本改不改由模型按需求判断，平台不做字面量兜底，也不把“没改脚本”当成错误；没改好时由用户反馈后继续交给模型
- 点选修改的返回可以只有 `scripts`：`element` 省略时 HTML/CSS 不变，只要有一个文件变了就保存；只改 JS 也走同一条版本/检查链路
- 文本修改会附上最近一次点选修改的 oid，用于处理“还是没变”这类反馈；助手消息不进上下文
- 生成提示词要求脚本用 `[data-oid="…"]` 选择元素；这条暂未做强制静态校验，老产物不追溯。由拼接、计算、接口数据得到的文字仍可能改不到，不做渲染结果校验
- 脚本依赖按“脚本用 `[data-oid]` 选择元素 + 生成时静态校验 + 编辑时扫描”补；Vue 产物（若采纳）用受控工具调用改源码，静态模式保留索引
- Vue 产物实验在 `experiments/vue-mode/`，不接主链路；10 条试点已达门槛（D13），阶段 6 用 22 条全量复核前不产品化
- 运行检查针对内存草稿，失败不写版本；最多自动修复 1 轮；没有可用浏览器时跳过检查
- 生成主链路使用文本协议（代码块、片段替换）；工具调用只用于非关键功能
- 产物是文件树 + 全量版本快照；回滚生成新版本
- 阶段 1 在请求线程内执行生成，接口按任务契约设计，阶段 4 换成后台任务

## 约定

- 个人项目，直接在 `main` 提交；跨多天的较大改动用短分支 `feat/<主题>`，合并前测试通过
- 后端监听 `127.0.0.1:8123`，由 Nginx 对外
- 确定性逻辑用单元测试驱动；模型交互用固定样例做契约测试；生成质量由评测集衡量，代码中不对模型输出写断言
- 模型调用返回额度不足或欠费错误时，立即告知用户
- 默认模型 `qwen3.8-flash`（`ONETOALL_AI_MODEL` 可换），请求固定带 `enable_thinking=false`，思考 token 也计费且生成代码用不上

## 构建与测试

```bash
cd deploy && docker compose up -d          # MySQL 3307 / Redis 6381
cd backend && mvn test                     # 单元测试
cd backend && bash run-local.sh            # 读取 ../.env.local，监听 8123
cd frontend && npm run dev                 # 5173，/api 代理到 8123
cd frontend && npm run build

cd experiments/vue-mode && npm install     # 仅首次
cd experiments/vue-mode && node run.mjs    # Vue A/B 试点，需要模型 Key 与本机 Edge
```

运行检查默认使用本机 Edge（`ONETOALL_BROWSER_CHANNEL=msedge`），没有浏览器时自动跳过；不会在启动时下载 Chromium。

数据库在远程机器时，先做 SSH 本地转发：`ssh -N -L 3307:127.0.0.1:3307 -L 6381:127.0.0.1:6381 <user>@<host>`。
