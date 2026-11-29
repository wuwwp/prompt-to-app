# 一生万物 · OneToAll

用自然语言生成可运行的网页应用，支持点选修改、版本回滚与一键部署。

> One prompt, a whole app.

## 功能

- 描述需求，生成多文件网页应用（HTML / CSS / JavaScript + Tailwind）
- 生成过程流式可见
- 在预览中点选元素，用自然语言精确修改
- 版本历史与一键回滚
- 一键部署，获得可访问地址
- 源码下载、配额与用量记录

## 技术栈

JDK 21 · Spring Boot 4.2 · Spring AI 2.1 · MyBatis-Plus · MySQL · Redis · Vue 3 + Arco Design · Nginx

## 项目状态

阶段 0（地基）尚未开始。进度见 [docs/STATUS.md](docs/STATUS.md)，路线见 [docs/ROADMAP.md](docs/ROADMAP.md)。

## 文档

- [架构设计](docs/ARCHITECTURE.md)
- [需求与验收](docs/REQUIREMENTS.md)
- [接口约定](docs/API.md)
- [数据库设计](docs/DATABASE.md)
- [路线图](docs/ROADMAP.md)
- [工程记录](docs/ENGINEERING_LOG.md)
- [项目状态](docs/STATUS.md)

## 本地依赖

```bash
cd deploy
cp .env.example .env
docker compose up -d
```

提供 MySQL（`127.0.0.1:3307`）与 Redis（`127.0.0.1:6381`），仅本机监听。

## 目录结构（计划）

```
backend/    Spring Boot 服务
frontend/   Vue 3 管理界面
docs/       设计、需求、路线与工程记录
```

## 许可

[MIT](LICENSE)
