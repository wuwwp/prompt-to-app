#!/usr/bin/env bash
# 本地启动：从仓库根的 .env.local 读取连接信息
set -euo pipefail
cd "$(dirname "$0")"
set -a
source ../.env.local
set +a
exec mvn spring-boot:run
