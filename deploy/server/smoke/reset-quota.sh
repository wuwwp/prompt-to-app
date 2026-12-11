#!/usr/bin/env bash
# 演示机专用：把管理员的体验次数打满，避免演示时被 5 次额度卡住
set -euo pipefail
docker exec onetoall-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -e "select user_id, experience_balance from onetoall.quota_account"'
if [ "${1:-show}" = "reset" ]; then
  docker exec onetoall-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "update onetoall.quota_account set experience_balance = 50"'
  echo "reset done:"
  docker exec onetoall-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -e "select user_id, experience_balance from onetoall.quota_account"'
fi
