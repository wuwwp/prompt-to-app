#!/usr/bin/env bash
# 冒烟：管理员登录 -> 查询当前用户 -> 列出应用
set -uo pipefail
set -a; . /opt/one-to-all/backend.env; set +a
BASE="${1:-http://127.0.0.1}"
J=/tmp/smoke-cookies.txt
rm -f "$J"

print() { printf '%s\n' "$1"; }

code=$(curl -s -o /tmp/smoke-login.json -w '%{http_code}' -m 20 -c "$J" \
  -H 'Content-Type: application/json' \
  -d "{\"account\":\"${ONETOALL_ADMIN_ACCOUNT}\",\"password\":\"${ONETOALL_ADMIN_PASSWORD}\"}" \
  "$BASE/api/auth/login")
print "login=$code"
head -c 200 /tmp/smoke-login.json | sed 's/\("token"\)[^,}]*/\1 <hidden>/'
print ""

code=$(curl -s -o /tmp/smoke-me.json -w '%{http_code}' -m 20 -b "$J" "$BASE/api/auth/me")
print "me=$code"
cat /tmp/smoke-me.json | head -c 300
print ""

code=$(curl -s -o /tmp/smoke-apps.json -w '%{http_code}' -m 20 -b "$J" "$BASE/api/apps")
print "apps=$code"
cat /tmp/smoke-apps.json | head -c 300
print ""
