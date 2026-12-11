#!/usr/bin/env bash
# 冒烟第 2 段：验收报告 -> 预览 -> 发布 -> 校验固定地址
set -uo pipefail
set -a; . /opt/one-to-all/backend.env; set +a
BASE="${1:-http://127.0.0.1}"
APP="${2:-4}"
J=/tmp/verify-cookies.txt
LOG=/opt/one-to-all/logs/verify.log
: > "$LOG"
log() { printf '%s %s\n' "$(date +%H:%M:%S)" "$*" >> "$LOG"; }

curl -s -m 20 -c "$J" -H 'Content-Type: application/json' \
  -d "{\"account\":\"${ONETOALL_ADMIN_ACCOUNT}\",\"password\":\"${ONETOALL_ADMIN_PASSWORD}\"}" \
  "$BASE/api/auth/login" -o /dev/null

tasks=$(curl -s -m 20 -b "$J" "$BASE/api/apps/$APP/tasks")
task_id=$(printf '%s' "$tasks" | jq -r '.data.items[] | select(.status=="succeeded") | .id' | head -1)
log "succeeded_task=$task_id"
curl -s -m 20 -b "$J" "$BASE/api/tasks/$task_id" | jq -r '.data.acceptanceReport' | head -c 800 | sed 's/^/ACCEPT: /' >> "$LOG"
log ""

# 预览
pv=$(curl -s -m 20 -b "$J" -o /tmp/preview.html -w '%{http_code}' "$BASE/api/apps/$APP/preview")
log "preview_api=$pv bytes=$(wc -c < /tmp/preview.html)"
head -c 120 /tmp/preview.html | tr '\n' ' ' >> "$LOG"; log ""

# 版本列表
vers=$(curl -s -m 20 -b "$J" "$BASE/api/apps/$APP/versions")
vid=$(printf '%s' "$vers" | jq -r '.data[0].id // .data.items[0].id' 2>/dev/null | head -1)
log "version=$vid raw=$(printf '%s' "$vers" | head -c 200)"

if [ -n "$vid" ] && [ "$vid" != "null" ]; then
  dep=$(curl -s -m 30 -b "$J" -H 'Content-Type: application/json' \
    -d "{\"versionId\":$vid}" "$BASE/api/apps/$APP/deploy")
  log "deploy=$(printf '%s' "$dep" | head -c 300)"
  url=$(printf '%s' "$dep" | jq -r '.data.url // empty')
  log "deploy_url=$url"
  if [ -n "$url" ]; then
    code=$(curl -s -m 15 -o /tmp/deployed.html -w '%{http_code}' "$url")
    log "deployed_http=$code bytes=$(wc -c < /tmp/deployed.html)"
  fi
fi
log DONE
