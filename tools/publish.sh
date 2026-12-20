#!/usr/bin/env bash
# 发布更新：构建 -> 生成增量补丁与 update.json -> 通过 WebDAV/HTTP PUT 上传到固定目录
# 用法：tools/publish.sh [--local] [--no-build] [--base APK] [--changelog 文本]
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd)"
cd "$HERE"

LOCAL=0
NO_BUILD=0
BASE_ARG=""
CHANGELOG="${CHANGELOG:-}"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --local) LOCAL=1 ;;
    --no-build) NO_BUILD=1 ;;
    --base) shift; BASE_ARG="${1:-}" ;;
    --changelog) shift; CHANGELOG="${1:-}" ;;
    -h|--help)
      echo "用法：tools/publish.sh [--local] [--no-build] [--base APK] [--changelog 文本]"
      exit 0
      ;;
    *)
      echo "未知参数：$1" >&2
      exit 2
      ;;
  esac
  shift
done

load_env_file() {
  local file="$1"
  [ -f "$file" ] || return 0
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in
      ''|'#'*) continue ;;
    esac
    local key="${line%%=*}"
    local val="${line#*=}"
    key="$(printf '%s' "$key" | tr -d '[:space:]')"
    case "$key" in
      UPDATE_BASE_URL|WEBDAV_USER|WEBDAV_PASS|UPDATE_AUTH_USER|UPDATE_AUTH_PASS|CHANGELOG) ;;
      *) continue ;;
    esac
    case "$val" in
      \"*\") val="${val#\"}"; val="${val%\"}" ;;
      \'*\') val="${val#\'}"; val="${val%\'}" ;;
    esac
    if [ -z "${!key+x}" ]; then
      export "$key=$val"
    fi
  done < "$file"
}
load_env_file "$HERE/publish.env"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT_VERSION="${BT_VERSION:-34.0.0}"
BT="$SDK/build-tools/$BT_VERSION"
[ -x "$BT/aapt2" ] || { echo "找不到 aapt2：$BT" >&2; exit 1; }

VER_CODE="$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
VER_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
if [ -z "$VER_CODE" ] || [ -z "$VER_NAME" ]; then
  echo "无法从 AndroidManifest.xml 读取版本号" >&2
  exit 1
fi

if [ "$NO_BUILD" = 0 ]; then
  "$HERE/build.sh"
fi

APK="$HERE/dist/Play5-Toolbox-v${VER_NAME}.apk"
[ -f "$APK" ] || { echo "找不到构建产物：$APK" >&2; exit 1; }

file_size() { wc -c < "$1" | tr -d ' '; }
sha256_file() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | awk '{print $1}'
  else
    sha256sum "$1" | awk '{print $1}'
  fi
}
apk_version_code() {
  "$BT/aapt2" dump badging "$1" 2>/dev/null \
    | sed -n "s/^package: .*versionCode='\([0-9][0-9]*\)'.*/\1/p" | head -n 1
}

STAGE="$(mktemp -d "${TMPDIR:-/tmp}/p5publish.XXXXXX")"
cleanup() { rm -rf "$STAGE"; }
trap cleanup EXIT

APK_NAME="$(basename "$APK")"
cp "$APK" "$STAGE/$APK_NAME"

BASE=""
if [ -n "$BASE_ARG" ]; then
  [ -f "$BASE_ARG" ] || { echo "基包不存在：$BASE_ARG" >&2; exit 1; }
  BASE="$BASE_ARG"
elif [ -d "$HERE/releases" ]; then
  best_vc=0
  best=""
  for f in "$HERE"/releases/*.apk; do
    [ -f "$f" ] || continue
    vc="$(apk_version_code "$f")"
    [ -n "$vc" ] || continue
    if [ "$vc" -lt "$VER_CODE" ] && [ "$vc" -gt "$best_vc" ]; then
      best_vc="$vc"
      best="$f"
    fi
  done
  BASE="$best"
fi

PATCH_FILE=""
PATCH_NAME=""
PATCH_BASE_VC=""
PATCH_BASE_SHA=""
if [ -n "$BASE" ] && [ -f "$BASE" ]; then
  bvc="$(apk_version_code "$BASE")"
  if [ -n "$bvc" ] && [ "$bvc" -lt "$VER_CODE" ]; then
    candidate="patch-${bvc}-${VER_CODE}.p5patch"
    if python3 "$HERE/tools/patch_tool.py" make "$BASE" "$APK" "$STAGE/$candidate"; then
      asz="$(file_size "$APK")"
      psz="$(file_size "$STAGE/$candidate")"
      if [ "$psz" -lt "$asz" ]; then
        PATCH_FILE="$STAGE/$candidate"
        PATCH_NAME="$candidate"
        PATCH_BASE_VC="$bvc"
        PATCH_BASE_SHA="$(sha256_file "$BASE")"
        echo "补丁：${candidate}（$psz 字节 < 完整包 $asz 字节）"
      else
        rm -f "$STAGE/$candidate"
        echo "补丁 $psz 字节不小于完整包 $asz 字节，本次仅发布完整包"
      fi
    else
      echo "生成补丁失败，本次仅发布完整包"
    fi
  fi
fi

[ -n "$CHANGELOG" ] || CHANGELOG="更新至 v${VER_NAME}"

PATCH_ARGS=()
if [ -n "$PATCH_FILE" ]; then
  PATCH_ARGS=(--patch "$PATCH_FILE" --patch-base-version "$PATCH_BASE_VC" \
    --patch-base-sha "$PATCH_BASE_SHA")
fi

python3 "$HERE/tools/make_update.py" \
  --apk "$STAGE/$APK_NAME" \
  --package local.play5.adb \
  --version-code "$VER_CODE" \
  --version-name "$VER_NAME" \
  --changelog "$CHANGELOG" \
  --out-dir "$STAGE" \
  ${PATCH_ARGS[@]+"${PATCH_ARGS[@]}"}

if [ "$LOCAL" = 1 ]; then
  mkdir -p "$HERE/server"
  cp "$STAGE/$APK_NAME" "$HERE/server/$APK_NAME"
  if [ -n "$PATCH_FILE" ]; then
    cp "$PATCH_FILE" "$HERE/server/$PATCH_NAME"
  fi
  cp "$STAGE/update.json" "$HERE/server/update.json"
  echo "本地发布完成：$HERE/server/update.json"
else
  : "${UPDATE_BASE_URL:?请在 publish.env 设置 UPDATE_BASE_URL（或使用 --local）}"
  BASEURL="${UPDATE_BASE_URL%/}/"
  UPLOAD_ARGS=(--fail --silent --show-error --retry 2 --connect-timeout 15 --max-time 300)
  if [ -n "${WEBDAV_USER:-}" ]; then
    UPLOAD_ARGS+=(-u "${WEBDAV_USER}:${WEBDAV_PASS:-}")
  fi
  upload() {
    local file="$1"
    local name="$2"
    echo "上传 $name ..."
    curl "${UPLOAD_ARGS[@]}" -T "$file" "$BASEURL$name"
  }
  if [ -n "$PATCH_FILE" ]; then
    upload "$PATCH_FILE" "$PATCH_NAME"
  fi
  upload "$STAGE/$APK_NAME" "$APK_NAME"
  upload "$STAGE/update.json" "update.json"
  echo "发布完成：$BASEURL"
fi

mkdir -p "$HERE/releases"
cp "$APK" "$HERE/releases/$APK_NAME"
echo "已记录发布版本：releases/$APK_NAME"
