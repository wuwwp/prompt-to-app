#!/usr/bin/env bash
# 2 核 4 GB 实机的后端启动脚本。
# 为什么这样设：4 GB 上内存预算约有 3.6 GB，MySQL 768 MB + RabbitMQ 512 MB + Redis 256 MB
# 占掉约 1.5 GB，剩下给 JVM 和 Chrome。堆固定 896 MB 是为了让 G1 有确定边界；
# ActiveProcessorCount=2 让 GC 线程数和 2 vCPU 对齐，避免多线程争抢；
# ExitOnOutOfMemoryError 让溢出立刻重启由 systemd 接管，而不是半死不活地拖住请求。
set -euo pipefail
set -a
. /opt/one-to-all/backend.env
set +a
cd /opt/one-to-all/src/backend
exec java -Xms256m -Xmx896m -XX:MaxMetaspaceSize=256m -XX:+ExitOnOutOfMemoryError \
  -XX:ActiveProcessorCount=2 -jar target/onetoall-backend-0.1.0-SNAPSHOT.jar
