# 容量验收

目标环境是 2 核 4 GB。平台服务串行执行生成和修改任务，同时让 5 个访客访问同一个已发布应用。普通页面请求要求错误率为 0，95 分位延迟低于 1 秒，服务不能因内存耗尽退出。

可以先使用 2 核 2 GB 做启动、登录、生成、发布和低并发冒烟。启动依赖时叠加 `docker-compose.2c2g.yml`，并保持监控 profile 关闭：

```bash
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.2c2g.yml up -d
```

2 核 2 GB 阶段把容量脚本并发设为 2，用于发现启动、内存和公开地址问题。5 个访客与 95 分位目标留到 2 核 4 GB 环境复验。

先在服务器启动基础依赖，并按部署环境启动后端、预览服务和 Nginx。确认一个公开成品地址后运行：

```bash
node scripts/eval/capacity.mjs \
  --url https://preview.example.com/apps/公开标识/ \
  --requests 100 \
  --concurrency 5
```

脚本输出 JSON，包含失败数、失败率、p50 和 p95。退出码为 0 时满足页面请求检查。生成任务的 3 次连续执行需要结合后端任务记录、模型成本和 JVM 内存观测一起记录。

`docker-compose.yml` 为 MySQL、Redis、RabbitMQ 和可选监控服务设置了资源上限。应用进程和 Nginx 使用宿主机资源，部署时需要另外为 JVM 设置合理的堆上限。
