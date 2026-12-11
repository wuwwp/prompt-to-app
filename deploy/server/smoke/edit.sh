#!/usr/bin/env bash
# 冒烟第 3 段：修改应用（edit 任务）
set -uo pipefail
set -a; . /opt/one-to-all/backend.env; set +a
BASE="${1:-http://127.0.0.1}"
APP="${2:-4}"
J=/tmp/edit-cookies.txt
LOG=/opt/one-to-all/logs/edit-smoke.log
: > "$LOG"
log() { printf '%s %s\n' "$(date +%H:%M:%S)" "$*" >> "$LOG"; }

curl -s -m 20 -c "$J" -H 'Content-Type: application/json' \
  -d "{\"account\":\"${ONETOALL_ADMIN_ACCOUNT}\",\"password\":\"${ONETOALL_ADMIN_PASSWORD}\"}" \
  "$BASE/api/auth/login" -o /dev/null
log "login done"

body=$(cat <<JSON
{"type":"edit","selector":"body","tag":"body","text":"待办清单","pagePath":"/","instruction":"把页面主标题改成“冒烟待办清单”，并在列表为空时显示“还没有待办”的提示文案。"}
JSON
)
resp=$(curl -s -m 20 -b "$J" -H 'Content-Type: application/json' -d "$body" "$BASE/api/apps/$APP/tasks")
tid=$(printf '%s' "$resp" | jq -r '.data.id // empty')
log "edit_task=$tid raw=$(printf '%s' "$resp" | head -c 200)"
[ -z "$tid" ] && { log FATAL; exit 1; }

prev=""
for i in $(seq 1 60); do
  sleep 10
  s=$(curl -s -m 20 -b "$J" "$BASE/api/tasks/$tid")
  st=$(printf '%s' "$s" | jq -r '.data.status')
  if [ "$st" != "$prev" ]; then
    log "status=$st progress=$(printf '%s' "$s" | jq -r '.data.progress') mem=$(free -m | awk 'NR==2{print $7}')M"
    prev="$st"
  fi
  case "$st" in
    succeeded|failed|canceled)
      log "FINAL=$st"
      log "detail=$(printf '%s' "$s" | jq -c '.data | {progress,errorMessage,cost,acceptanceReport}' | head -c 700)"
      break;;
  esac
done
log DONE
