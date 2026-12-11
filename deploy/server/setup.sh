#!/usr/bin/env bash
# 腾讯云 2 核 4G 实例：合成后端环境变量与 compose .env，全程不打印密钥
set -euo pipefail

SRC=/tmp/secrets.env
APP=/opt/one-to-all
PUBLIC_IP="${1:?need public ip}"

install -m 600 "$SRC" "$APP/backend.env"
mkdir -p "$APP/data/deploy" "$APP/logs"

override() { printf '%s=%s\n' "$1" "$2" >> "$APP/backend.env"; }
override ONETOALL_MYSQL_HOST 127.0.0.1
override ONETOALL_MYSQL_PORT 3307
override ONETOALL_REDIS_HOST 127.0.0.1
override ONETOALL_REDIS_PORT 6381
override ONETOALL_RABBITMQ_HOST 127.0.0.1
override ONETOALL_RABBITMQ_PORT 5672
override ONETOALL_PREVIEW_PORT 8082
override ONETOALL_PREVIEW_BASE_URL "http://${PUBLIC_IP}"
override ONETOALL_DEPLOY_BASE_URL "http://${PUBLIC_IP}"
override ONETOALL_DEPLOY_ROOT "$APP/data/deploy"
override ONETOALL_VUE_TEMPLATE_DIR "$APP/src/backend/vue-template"
override ONETOALL_BROWSER_CHANNEL chrome
override ONETOALL_COOKIE_SECURE false
override ONETOALL_QUEUE_CONSUMERS 1
override ONETOALL_RUNTIME_CHECK true
override ONETOALL_RUNTIME_TIMEOUT 45
override MANAGEMENT_HEALTH_MAIL_ENABLED false

{
  printf 'MYSQL_ROOT_PASSWORD=%s\n' "$(sed -n 's/^ONETOALL_MYSQL_ROOT_PASSWORD=//p' "$APP/backend.env" | tail -1)"
  printf 'MYSQL_DATABASE=%s\n' "$(sed -n 's/^ONETOALL_MYSQL_DATABASE=//p' "$APP/backend.env" | tail -1)"
  printf 'MYSQL_USER=%s\n' "$(sed -n 's/^ONETOALL_MYSQL_USER=//p' "$APP/backend.env" | tail -1)"
  printf 'MYSQL_PASSWORD=%s\n' "$(sed -n 's/^ONETOALL_MYSQL_PASSWORD=//p' "$APP/backend.env" | tail -1)"
  printf 'REDIS_PASSWORD=%s\n' "$(sed -n 's/^ONETOALL_REDIS_PASSWORD=//p' "$APP/backend.env" | tail -1)"
  printf 'RABBITMQ_USER=%s\n' "$(sed -n 's/^ONETOALL_RABBITMQ_USER=//p' "$APP/backend.env" | tail -1)"
  printf 'RABBITMQ_PASSWORD=%s\n' "$(sed -n 's/^ONETOALL_RABBITMQ_PASSWORD=//p' "$APP/backend.env" | tail -1)"
} > "$APP/src/deploy/.env"
chmod 600 "$APP/src/deploy/.env"

shred -u "$SRC" 2>/dev/null || rm -f "$SRC"

echo "backend.env lines: $(wc -l < "$APP/backend.env")"
sed 's/=.*/=<hidden>/' "$APP/src/deploy/.env"
for k in ONETOALL_MYSQL_PASSWORD ONETOALL_REDIS_PASSWORD ONETOALL_RABBITMQ_PASSWORD ONETOALL_JWT_SECRET ONETOALL_ADMIN_ACCOUNT ONETOALL_ADMIN_PASSWORD DASHSCOPE_API_KEY; do
  if grep -q "^${k}=..*" "$APP/backend.env"; then echo "  $k ok"; else echo "  $k EMPTY"; fi
done
grep -E "^ONETOALL_(PREVIEW|DEPLOY)_BASE_URL|^ONETOALL_RUNTIME_CHECK" "$APP/backend.env"
