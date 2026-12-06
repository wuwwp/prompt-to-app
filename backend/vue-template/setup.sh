#!/usr/bin/env bash
# 部署时执行一次：把 Vue 产物的固定依赖装好，生成时不再联网安装。
set -euo pipefail
cd "$(dirname "$0")"
npm ci --no-audit --no-fund
echo "vue template ready: $(node -v)"
