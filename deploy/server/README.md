# 2 核 4 GB 单机部署配方

目标：一台腾讯云轻量（Ubuntu 24.04、2 vCPU、4 GB、60 G 盘）同时跑依赖容器、后端和非生产环境够用的浏览器验收。
实测结果见 [评测记录](../../docs/EVALS.md#云服务器-2-核-4-gb-验收2026-12-11)。

## 分步

1. 装运行时：`openjdk-21-jdk-headless`、`maven`、`nginx`、`docker.io`、`docker-compose-v2`；Node 22 解压到 `/opt/node` 并软链到 `/usr/local/bin`；Chrome 用 Google 官方 deb 包安装（验收需要真实浏览器）。
2. Docker 拉不动时写 `/etc/docker/daemon.json` 用 `https://mirror.ccs.tencentyun.com` 做镜像加速，然后 `systemctl restart docker`。
3. 源码解包到 `/opt/one-to-all/src`，`ubuntu` 用户持有；Maven 用国内镜像的 `~/.m2/settings.xml`；`cd backend && mvn -DskipTests package`。
4. **Vue 模板依赖必须在服务器上装**：`cd backend/vue-template && npm ci --no-audit --no-fund`。见下面第一条坑。
5. 依赖容器：`docker compose -f docker-compose.yml -f server/docker-compose.4g.yml up -d`，端口只绑 `127.0.0.1`。
6. 环境变量写成 `/opt/one-to-all/backend.env`（600），再由它生成 compose 用的 `deploy/.env`；两份都别入库。
7. 后端用 `onetoall-backend-4g.service` + `start-backend-4g.sh` 交给 systemd，日志 append 到 `/opt/one-to-all/logs/backend.log`。
8. 前端静态文件放 `/var/www/onetoall/frontend`，Nginx 用 `../nginx/onetoall-ip.conf`，删掉 `sites-enabled/default`。

## 四个坑（都真实踩过）

- **跨平台 `node_modules` 不可复用**：在 Windows 装的依赖里，`vite 8` 依赖的 `rolldown` 只有 win32 原生模块，到 Linux 上构建直接报 `Cannot find native binding`。必须在目标平台跑一次 `npm ci`（国内可先 `npm config set registry https://registry.npmmirror.com`），30 秒内装完。
- **打包丢可执行位**：Windows 打 tar 包会让 `node_modules/.bin/*` 丢掉 `+x`，首次构建报 `vue-tsc: Permission denied`。解包后 `chmod -R +x node_modules/.bin`。
- **root 下 Chrome 拒绝启动**：`PlaywrightRuntimeChecker` 已显式 `setChromiumSandbox(false)`；服务仍建议用普通用户跑，别用 root。
- **没有 SMTP 时 readiness 恒 503**：设 `MANAGEMENT_HEALTH_MAIL_ENABLED=false`。

## 脚本

都在服务器上以 `ubuntu` 身份运行，路径固定为 `/opt/one-to-all`。

| 脚本 | 用途 |
| --- | --- |
| `setup.sh <公网IP>` | 把 `/tmp/secrets.env` 装成 `/opt/one-to-all/backend.env`（600），补齐端口与公开地址，再生成 compose 用的 `deploy/.env`，最后销毁临时文件；全程不打印密钥 |
| `smoke/login.sh [base]` | 管理员登录，token 打码输出 |
| `smoke/generate.sh [base]` | 新建“冒烟-待办清单”应用并跑一次生成任务，日志 `logs/gen-smoke.log` |
| `smoke/edit.sh [base] [appId]` | 固定指令的修改任务，日志 `logs/edit-smoke.log` |
| `smoke/edit-arg.sh [base] [appId] "<指令>"` | 自定义指令的修改任务，日志 `logs/edit-arg.log` |
| `smoke/verify.sh <base> <appId>` | 预览 + 发布 + 公网探活 |
| `smoke/reset-quota.sh [reset]` | 查看或把体验次数重置为 50，演示前用 |

长任务不要用 `&` 挂后台（SSH 会挂住），用 `sudo systemd-run --unit=gen1 --collect bash ...`。

## 容量基线

4 GB 上容器 + 后端常驻约 1.1 GB，生成期间浏览器验收会把后端整棵进程树推到约 1.9 GB 峰值，距 `MemoryMax=2400M` 仍有约 500 MB 余量。已发布的静态产物走 Nginx，不经过 JVM，20 次并发 2 与 60 次并发 5 都是 0 失败、p95 60 ms 级。
