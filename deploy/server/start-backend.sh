# 后端启动包装：环境变量来自 /opt/one-to-all/backend.env（不入库）
#!/usr/bin/env bash
set -euo pipefail
set -a
. /opt/one-to-all/backend.env
set +a
cd /opt/one-to-all/src/backend
exec java -Xms128m -Xmx320m -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError \
  -XX:ActiveProcessorCount=2 -jar target/onetoall-backend-0.1.0-SNAPSHOT.jar
