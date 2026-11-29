# 项目状态

> 每个阶段结束时更新本文件。新会话（或 compact 之后）按此顺序恢复：CLAUDE.md → 本文件 → ROADMAP 当前阶段 → REQUIREMENTS 对应条目。

## 当前

- 阶段：0 地基（已完成）
- 最近更新：2026-11-29
- 进行中：无
- 阻塞：无

## 已完成

- 阶段 0：注册登录与 JWT、角色权限、应用 CRUD、前后端骨架
- 仓库：`wuwwp/prompt-to-app`，主分支 `main`
- 环境：内网虚拟机安装 JDK 21、Maven 3.9.16、Node 22；MySQL 8.4（`127.0.0.1:3307`）与 Redis（`127.0.0.1:6381`）容器运行中；SSH 免密已配置
- 模型：百炼 Key 验证通过，`qwen3-coder-flash` 流式正常，首字约 0.35 秒，未触发额度错误

## 阶段交接记录

| 阶段 | 完成日期 | 验收结果 | 演示地址 | 已知问题 | 下一阶段入口 |
|---|---|---|---|---|---|
| 0 地基 | 2026-11-29 | R1–R5 通过；13 个单元测试 | 本地 5173 | 集成测试未自动化；CSRF 关闭依赖 SameSite=Strict | 阶段 1：模型接入与生成任务 |
| 1 生成闭环 | - | - | - | - | - |

## 阶段 0 交接（2026-11-29）

- 完成的需求：R1–R5
- 验收结果：REQUIREMENTS §4 阶段 0 全绿；后端 13 个单元测试通过；curl 与浏览器实测注册、登录、登出、创建、改名、删除、越权 403
- 运行方式：依赖 `deploy/docker-compose.yml`；后端 `backend/run-local.sh`；前端 `npm run dev`；远程数据库先做 SSH 本地转发
- 演示步骤：注册账号 → 登录 → 创建应用 → 列表看到 → 进详情 → 改名 → 删除
- 已知问题：本机无 Docker，集成测试暂未自动化；CSRF 关闭，依赖 SameSite=Strict；开发环境 Cookie 未启用 Secure
- 下一阶段前置：模型 Key 已验证；`generation_task`、`app_file`、`app_version` 表已建
- 关键入口：`AuthController`、`AppController`、`SecurityConfig`、`V1__init.sql`
- 决策变更：Spring Boot 4 使用 Jackson 3，Flyway 自动配置拆为独立模块，详见 ENGINEERING_LOG

## 交接记录模板

```
### 阶段 N 交接（日期）
- 完成的需求：R… / N…
- 验收结果：REQUIREMENTS §4 清单全绿（附报告或截图路径）
- 运行方式：启动命令、端口、依赖
- 演示步骤：从登录到看到效果的最短路径
- 已知问题：现象 + 临时绕过
- 下一阶段前置：必须已经具备的条件
- 关键入口：Controller / Service / 表 / 配置
- 决策变更：与文档不一致之处及原因
```

## 阶段结束检查

- [x] REQUIREMENTS §4 对应清单全部勾选（阶段 0）
- [x] ROADMAP 对应阶段标记完成
- [x] ENGINEERING_LOG 记录本阶段的问题与方案
- [x] 本文件写入交接记录
- [x] 演示可从零复现（命令与步骤写入本文件）
- [ ] 提交前确认内部文件未入库（提交时检查）
