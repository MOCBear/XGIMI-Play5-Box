#!/usr/bin/env bash
# 在电脑上验证与极米 Play5 的网络 ADB 连接。
# 用法：./verify-connection.sh [投影仪IP] [端口]
set -u

IP="${1:-10.81.20.13}"
PORT="${2:-5555}"
TARGET="$IP:$PORT"

OS="$(uname -s)"
if [ "$OS" = "Darwin" ]; then
  PING_ARGS="-c 1 -W 2000"
  NC_CHECK() { nc -z -G 3 "$1" "$2" >/dev/null 2>&1; }
else
  PING_ARGS="-c 1 -W 2"
  NC_CHECK() { nc -z -w 3 "$1" "$2" >/dev/null 2>&1; }
fi

say() { printf '%s\n' "$*"; }

# macOS 没有 timeout 命令；这里用后台进程 + 计时的方式实现 10 秒超时。
adb_connect_timeout() {
  local tmp pid i
  tmp="$(mktemp 2>/dev/null || echo /tmp/adb-connect.$$)"
  adb connect "$TARGET" >"$tmp" 2>&1 &
  pid=$!
  i=0
  while [ $i -lt 10 ]; do
    kill -0 "$pid" 2>/dev/null || break
    sleep 1
    i=$((i + 1))
  done
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null
    say "   adb connect 超过 10 秒仍未返回，目标很可能不可达。"
  fi
  cat "$tmp" 2>/dev/null
  rm -f "$tmp"
}

say "== 本机网卡地址 =="
if command -v ifconfig >/dev/null 2>&1; then
  ifconfig 2>/dev/null | grep -E "inet (10|172|192)\."
else
  ip -4 addr show 2>/dev/null | grep -E "inet (10|172|192)\."
fi

say ""
say "== 1. 连通性检查：$IP =="
# shellcheck disable=SC2086
if ping $PING_ARGS "$IP" >/dev/null 2>&1; then
  say "   ping 通"
else
  say "   ping 不通（有些设备禁 ping，继续看端口）"
fi

if command -v nc >/dev/null 2>&1; then
  if NC_CHECK "$IP" "$PORT"; then
    say "   TCP $PORT 可连接"
  else
    say "   TCP $PORT 连接失败"
  fi
else
  say "   未找到 nc，跳过端口检查"
fi

say ""
say "== 2. adb connect $TARGET =="
adb_connect_timeout

sleep 2
say ""
say "== 3. adb devices =="
adb devices 2>&1

STATE="$(adb devices 2>/dev/null | awk -v t="$TARGET" '$1==t {print $2}')"
say ""
say "== 4. 结果 =="
case "$STATE" in
  device)
    say "   连接成功，正在验证 shell："
    adb -s "$TARGET" shell id 2>&1
    ;;
  unauthorized)
    say "   未授权：请在投影仪上勾选『始终允许』并确定，然后执行："
    say "   adb disconnect $TARGET && adb connect $TARGET"
    ;;
  offline)
    say "   离线：执行 adb disconnect $TARGET && adb connect $TARGET 重试"
    ;;
  "")
    say "   设备未出现在 adb devices 中。"
    say "   若电脑与投影仪不在同一子网，或路由器做了 AP 隔离，就会这样。"
    say "   先用上面『本机网卡地址』与投影仪设置里的 IP 对比前两段（如 10.81.30 与 10.81.20）。"
    ;;
  *)
    say "   状态：$STATE"
    ;;
esac
