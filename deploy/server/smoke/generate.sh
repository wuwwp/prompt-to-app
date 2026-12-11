#!/usr/bin/env bash
# 冒烟：创建应用 -> 触发生成任务 -> 轮询状态
set -uo pipefail
set -a; . /opt/one-to-all/backend.env; set +a
BASE="${1:-http://127.0.0.1}"
J=/tmp/gen-cookies.txt
LOG=/tmp/gen-smoke.log
: > "$LOG"

log() { printf '%s %s\n' "$(date +%H:%M:%S)" "$*" >> "$LOG"; }

login() {
  curl -s -m 20 -c "$J" -H 'Content-Type: application/json' \
    -d "{\"account\":\"${ONETOALL_ADMIN_ACCOUNT}\",\"password\":\"${ONETOALL_ADMIN_PASSWORD}\"}" \
    "$BASE/api/auth/login" -o /tmp/gen-login.json
}

login
log "login done"

app_json=$(curl -s -m 20 -b "$J" -H 'Content-Type: application/json' \
  -d '{"name":"冒烟-待办清单","initPrompt":"做一个简洁的待办清单应用：可以新增、完成、删除待办，支持按状态筛选，数据保存在浏览器本地存储。"}' \
  "$BASE/api/apps")
app_id=$(printf '%s' "$app_json" | sed -n 's/.*"id":\([0-9]*\).*/\1/p' | head -1)
log "app_create=$app_id raw=$(printf '%s' "$app_json" | head -c 160)"

if [ -z "$app_id" ]; then log "FATAL no app id"; exit 1; fi

task_json=$(curl -s -m 20 -b "$J" -H 'Content-Type: application/json' \
  -d '{"instruction":"做一个简洁的待办清单应用：可以新增、完成、删除待办，支持按状态筛选，数据保存在浏览器本地存储。"}' \
  "$BASE/api/apps/$app_id/tasks")
task_id=$(printf '%s' "$task_json" | sed -n 's/.*"id":\([0-9]*\).*/\1/p' | head -1)
log "task_create=$task_id raw=$(printf '%s' "$task_json" | head -c 200)"
if [ -z "$task_id" ]; then log "FATAL no task id"; exit 1; fi

prev=""
for i in $(seq 1 90); do
  sleep 10
  body=$(curl -s -m 20 -b "$J" "$BASE/api/tasks/$task_id")
  st=$(printf '%s' "$body" | sed -n 's/.*"status":"\([a-zA-Z_]*\)".*/\1/p' | head -1)
  mem=$(free -m | awk 'NR==2{print $7}')
  if [ "$st" != "$prev" ]; then
    log "status=$st avail_mem=${mem}M"
    prev="$st"
  fi
  case "$st" in
    success|failed|canceled|cancelled)
      log "FINAL status=$st"
      log "detail=$(printf '%s' "$body" | head -c 900)"
      break;;
  esac
done
log "DONE"
