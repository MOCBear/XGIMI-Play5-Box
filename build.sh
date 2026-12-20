#!/usr/bin/env bash
# 离线构建 + 签名：aapt2 -> javac -> d8 -> zipalign -> apksigner
# 不依赖 Gradle，只需要 Android SDK build-tools / platform 与本机 JDK。
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE"

APP_NAME="Play5-Toolbox"
BUILD="$HERE/build"
OUT="$HERE/dist"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"

BT_VERSION="${BT_VERSION:-34.0.0}"
API_LEVEL="${API_LEVEL:-30}"

BT="$SDK/build-tools/$BT_VERSION"
ANDROID_JAR="$SDK/platforms/android-$API_LEVEL/android.jar"
[ -x "$BT/aapt2" ] || { echo "找不到 aapt2：$BT"; exit 1; }
[ -f "$ANDROID_JAR" ] || { echo "找不到 android.jar：$ANDROID_JAR"; exit 1; }

KS="$HERE/keystore/play5-adb.jks"
KS_PASS="${KS_PASS:-play5adb2024}"
KS_ALIAS="${KS_ALIAS:-play5adb}"
KS_DNAME="${KS_DNAME:-CN=Play5 ADB Tool, OU=Local, O=Play5ADB, L=Local, ST=Local, C=CN}"

# 读取 publish.env（不执行其中的内容），环境变量优先。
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
      UPDATE_BASE_URL|WEBDAV_USER|WEBDAV_PASS|UPDATE_AUTH_USER|UPDATE_AUTH_PASS) ;;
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

UPDATE_BASE_URL="${UPDATE_BASE_URL:-https://github.com/MOCBear/XGIMI-Play5-Box/releases/latest/download/}"
UPDATE_AUTH_USER="${UPDATE_AUTH_USER:-}"
UPDATE_AUTH_PASS="${UPDATE_AUTH_PASS:-}"

VERSION_CODE="$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml | head -n 1)"
if [ -z "$VERSION_CODE" ] || [ -z "$VERSION_NAME" ]; then
  echo "无法从 AndroidManifest.xml 读取 versionCode/versionName"
  exit 1
fi

rm -rf "$BUILD"
mkdir -p "$BUILD/res" "$BUILD/gen/local/play5/adb" "$BUILD/classes" "$BUILD/dex" "$OUT"

echo "==> 1/6 编译资源"
"$BT/aapt2" compile --dir app/src/main/res -o "$BUILD/res/resources.zip"

echo "==> 生成更新配置 UpdateDefaults（version $VERSION_NAME / ${VERSION_CODE}）"
python3 - "$BUILD/gen/local/play5/adb/UpdateDefaults.java" \
  "$UPDATE_BASE_URL" "$UPDATE_AUTH_USER" "$UPDATE_AUTH_PASS" <<'PY'
import json
import sys

path, base, user, pwd = sys.argv[1:5]
with open(path, "w", encoding="utf-8") as f:
    f.write("package local.play5.adb;\n\n")
    f.write("// 由 build.sh 根据 publish.env 生成，请勿手工修改。\n")
    f.write("final class UpdateDefaults {\n")
    f.write("    static final String BASE_URL = %s;\n" % json.dumps(base, ensure_ascii=False))
    f.write("    static final String AUTH_USER = %s;\n" % json.dumps(user, ensure_ascii=False))
    f.write("    static final String AUTH_PASS = %s;\n" % json.dumps(pwd, ensure_ascii=False))
    f.write("}\n")
PY

echo "==> 2/6 链接资源并生成 R.java"
"$BT/aapt2" link \
  -o "$BUILD/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  -R "$BUILD/res/resources.zip" \
  --min-sdk-version 21 \
  --target-sdk-version 30 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "==> 3/6 编译 Java"
find app/src/main/java "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
if ! javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$ANDROID_JAR" \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt" > "$BUILD/javac.log" 2>&1; then
  cat "$BUILD/javac.log"
  echo "javac 编译失败"
  exit 1
fi
grep -v 'bootstrap class path' "$BUILD/javac.log" || true

echo "==> 4/6 dex"
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 21 --release \
  --output "$BUILD/dex" @"$BUILD/classes.txt"

echo "==> 5/6 打包 APK"
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD/dex" && zip -q -X "$BUILD/unsigned.apk" classes*.dex)

"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "==> 6/6 签名"
if [ ! -f "$KS" ]; then
  echo "    生成新签名密钥：$KS"
  mkdir -p "$HERE/keystore"
  keytool -genkeypair -v \
    -keystore "$KS" \
    -alias "$KS_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "$KS_DNAME" >/dev/null 2>&1
fi

APK="$OUT/${APP_NAME}-v${VERSION_NAME}.apk"
"$BT/apksigner" sign \
  --ks "$KS" \
  --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --min-sdk-version 21 \
  --out "$APK" \
  "$BUILD/aligned.apk"

echo
echo "==> 完成：${APK}（versionCode=${VERSION_CODE}）"
"$BT/apksigner" verify --print-certs --verbose "$APK" | sed -n '1,20p'
ls -lh "$APK"
