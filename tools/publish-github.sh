#!/usr/bin/env bash
# 构建并发布到 GitHub Releases。
#
# 默认更新源：
#   https://github.com/<owner>/<repo>/releases/latest/download/
# 因此每个 Release 都需要附带 update.json 与 Play5-Toolbox-v<version>.apk。
#
# 用法：
#   tools/publish-github.sh [--no-build] [--changelog 文本] [--tag vX.Y.Z]
#
# 依赖：gh CLI 已登录（gh auth login），本地有可用的 Android SDK。
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd)"
cd "$HERE"

NO_BUILD=0
TAG=""
CHANGELOG="${CHANGELOG:-}"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --no-build) NO_BUILD=1 ;;
    --changelog) shift; CHANGELOG="${1:-}" ;;
    --tag) shift; TAG="${1:-}" ;;
    -h|--help)
      echo "用法：tools/publish-github.sh [--no-build] [--changelog 文本] [--tag vX.Y.Z]"
      exit 0
      ;;
    *)
      echo "未知参数：$1" >&2
      exit 2
      ;;
  esac
  shift
done

command -v gh >/dev/null 2>&1 || { echo "找不到 gh CLI，请先安装并执行 gh auth login" >&2; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "找不到 python3" >&2; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "gh 尚未登录，请先执行 gh auth login" >&2; exit 1; }

REPO="$(gh repo view --json nameWithOwner -q .nameWithOwner 2>/dev/null || true)"
[ -n "$REPO" ] || { echo "无法确定当前 GitHub 仓库，请确认 origin 指向目标仓库" >&2; exit 1; }

VER_CODE="$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
VER_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
if [ -z "$VER_CODE" ] || [ -z "$VER_NAME" ]; then
  echo "无法从 AndroidManifest.xml 读取 versionCode/versionName" >&2
  exit 1
fi
[ -n "$TAG" ] || TAG="v$VER_NAME"

if [ -n "$(git status --porcelain)" ]; then
  echo "提示：工作区有未提交修改；Release 标签将指向当前已提交的 HEAD，未提交内容不会进入源码标签。" >&2
fi

# 由仓库地址生成默认更新源，避免依赖本机 publish.env 里的旧服务器。
export UPDATE_BASE_URL="https://github.com/${REPO}/releases/latest/download/"
export UPDATE_AUTH_USER=""
export UPDATE_AUTH_PASS=""

if [ "$NO_BUILD" = 0 ]; then
  "$HERE/build.sh"
fi

APK="$HERE/dist/Play5-Toolbox-v${VER_NAME}.apk"
[ -f "$APK" ] || { echo "找不到构建产物：$APK" >&2; exit 1; }

NOTES="$(awk -v ver="$VER_NAME" '
  $0 == "## v" ver { found = 1; next }
  found && /^## / { exit }
  found { print }
' "$HERE/CHANGELOG.md")"
if [ -z "$NOTES" ]; then
  NOTES="更新至 v${VER_NAME}"
fi
if [ -z "$CHANGELOG" ]; then
  CHANGELOG="更新至 v${VER_NAME}"
fi

python3 "$HERE/tools/make_update.py" \
  --apk "$APK" \
  --package local.play5.adb \
  --version-code "$VER_CODE" \
  --version-name "$VER_NAME" \
  --changelog "$CHANGELOG" \
  --out-dir "$HERE/dist"

UPDATE_JSON="$HERE/dist/update.json"

if gh release view "$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" "$APK" "$UPDATE_JSON" --clobber
  gh release edit "$TAG" --title "$TAG" --notes "$NOTES" --latest
else
  gh release create "$TAG" "$APK" "$UPDATE_JSON" \
    --target "$(git rev-parse HEAD)" \
    --title "$TAG" \
    --notes "$NOTES" \
    --latest
fi

echo "已发布 $TAG"
echo "更新源：https://github.com/${REPO}/releases/latest/download/"
echo "Release：https://github.com/${REPO}/releases/tag/${TAG}"
