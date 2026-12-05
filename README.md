# 一生万物 · OneToAll

用自然语言生成可运行的网页应用，支持点选修改、版本回滚与一键部署。

> One prompt, a whole app.

## 功能

- 描述需求，生成多文件网页应用（HTML / CSS / JavaScript + Tailwind）
- 生成过程流式可见；静态检查 + 浏览器运行检查，失败自动修复一轮
- 在预览中点选元素，用自然语言精确修改
- 版本历史与一键回滚
- 一键发布到应用固定地址，重新发布更新内容；支持下线
- 下载纯净源码 ZIP；配额与用量记录

## 技术栈

JDK 21 · Spring Boot 4.2 · Spring AI 2.1 · MyBatis-Plus · MySQL · Redis · RabbitMQ · Vue 3 + Arco Design · Nginx

## 项目状态

阶段 3（部署发布）已完成：描述需求生成多文件网页应用，产物经过静态与浏览器运行检查；预览里点选元素即可局部修改，每次修改都是一个新版本，可对比上一版、随时回滚；发布到应用固定地址，支持下线与源码下载。编辑链路已改为模型工具循环（`docs/modules/EDITING.md`）。下一步是阶段 4（任务化与配额）。进度见 [docs/STATUS.md](docs/STATUS.md)，路线见 [docs/ROADMAP.md](docs/ROADMAP.md)。

## 文档

- [总体架构](docs/ARCHITECTURE.md)
- [技术栈](docs/TECH_STACK.md)
- [模块设计：生成](docs/modules/GENERATION.md)、[编辑](docs/modules/EDITING.md)、[预览与发布](docs/modules/PUBLISHING.md)
- [需求与验收](docs/REQUIREMENTS.md)
- [接口约定](docs/API.md)
- [数据库设计](docs/DATABASE.md)
- [路线图](docs/ROADMAP.md)
- [工程记录](docs/ENGINEERING_LOG.md)
- [性能记录](docs/PERFORMANCE.md)
- [项目状态](docs/STATUS.md)

## 本地依赖

```bash
cd deploy
cp .env.example .env
docker compose up -d
```

提供 MySQL（`127.0.0.1:3307`）、Redis（`127.0.0.1:6381`）与 RabbitMQ（`127.0.0.1:5672`，管理界面 `15672`），仅本机监听。

## 本地运行

```bash
# 1. 依赖
cd deploy && cp .env.example .env && docker compose up -d

# 2. 后端（读取仓库根 .env.local）
cd backend && bash run-local.sh

# 3. 前端
cd frontend && npm install && npm run dev
```

浏览器打开 http://localhost:5173，预览服务在 http://127.0.0.1:8081。

后端读取仓库根目录的 `.env.local`，至少需要：

- `ONETOALL_JWT_SECRET`：至少 32 字节
- `ONETOALL_MYSQL_*`、`ONETOALL_REDIS_*`：数据库与 Redis
- `ONETOALL_RABBITMQ_*`：RabbitMQ 连接（默认 `127.0.0.1:5672`，用户 `onetoall`）
- `ONETOALL_AI_API_KEY`（或 `DASHSCOPE_API_KEY`）：OpenAI 兼容模型服务
- 可选：`ONETOALL_AI_BASE_URL`、`ONETOALL_AI_MODEL`（默认 `qwen3.8-flash`）、`ONETOALL_PREVIEW_BASE_URL`
- 可选：`ONETOALL_DEPLOY_ROOT`（发布目录，默认 `./data/deploy`）、`ONETOALL_DEPLOY_BASE_URL`（默认同预览地址）

运行检查使用本机 Edge/Chrome：默认 `ONETOALL_BROWSER_CHANNEL=msedge`，没有浏览器时自动跳过；可用 `ONETOALL_RUNTIME_CHECK=false` 关闭，`ONETOALL_RUNTIME_RETRIES` 控制自动修复轮数。

初始管理员由 `ONETOALL_ADMIN_ACCOUNT` 与 `ONETOALL_ADMIN_PASSWORD` 创建。

数据库在远程开发机时，先做 SSH 本地端口转发：

```bash
ssh -N -L 3307:127.0.0.1:3307 -L 6381:127.0.0.1:6381 <user>@<dev-host>
```

## 目录结构

```
backend/      Spring Boot 服务与预览服务
frontend/     Vue 3 管理界面
docs/         架构、需求、路线、模块设计与工程记录
  modules/    生成、编辑、预览与发布的内部设计
deploy/       docker-compose 与 Nginx 示例
experiments/  Vue 产物 A/B 试点原型
```

## 许可

[MIT](LICENSE)
