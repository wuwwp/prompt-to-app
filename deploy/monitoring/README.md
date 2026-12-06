# 可选的运维视图

业务看板在平台内（管理页，查任务表）；这里给的是运维视角：Prometheus 抓取
`/actuator/prometheus`，Grafana 展示请求量、耗时、队列积压与 JVM 指标。

默认不启动，不影响产品与验收。按当前环境选一种方式。

## 方式 A：Docker Desktop（推荐，后端和 Docker 在同一台机器）

```bash
cd deploy
docker compose --profile monitoring up -d prometheus grafana
```

- Prometheus: http://127.0.0.1:9090
- Grafana: http://127.0.0.1:3000（默认 `admin` / `admin`，首次登录后修改）

Docker Desktop 通过 `host.docker.internal` 访问宿主机回环地址，默认配置即可。

## 方式 B：不装 Docker，直接跑二进制（Windows）

1. 从 GitHub Releases 下载 Prometheus 和 Grafana 的 Windows 压缩包并解压。
2. 启动 Prometheus（在本仓库根目录执行，路径按实际解压目录调整）：

   ```bash
   prometheus.exe --config.file=deploy/monitoring/prometheus.local.yml
   ```

   `prometheus.local.yml` 抓的是 `127.0.0.1:8124`，适用于本机二进制。

3. 启动 Grafana：

   ```bash
   bin/grafana.exe server --homepath .
   ```

4. 打开 Grafana，添加数据源 `Prometheus`，地址 `http://127.0.0.1:9090`；
   再导入 `deploy/monitoring/grafana/dashboards/onetoall.json`。

## 方式 C：远程 VM（不推荐）

当前 VM 无外网，Prometheus / Grafana 镜像需要先在本机下载再 `docker load` 导入；
后端管理端口又只绑本机，容器无法直接访问。要走通需要额外的反向隧道或主机网络
代理，投入大于收益。测试阶段优先用方式 A 或 B。

## 验证清单

1. Prometheus 的 Status → Targets 中 `onetoall` 为 `UP`。
2. 查询 `onetoall_task_queue_depth`、`onetoall_outbox_pending` 有数值。
3. 提交一次生成，`onetoall_task_submitted_total` 增加；任务结束后
   `onetoall_task_finished_total` 与 `onetoall_task_tokens_total` 出现。
4. 连续提交触发限流，`onetoall_rate_limit_rejected_total` 增加。
5. Grafana 大盘 `OneToAll · Ops` 能画出任务吞吐、耗时、队列与拦截曲线。

指标在进程重启后清零，长期趋势由 Prometheus 自己保留；业务看板不受影响。
