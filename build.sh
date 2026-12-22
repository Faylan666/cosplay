#!/usr/bin/env bash
#
# cos / coss 手工构建脚本（无 Gradle）
#
# 用法:
#   ./build.sh cos        # 生成 cos.apk
#   ./build.sh coss       # 生成 coss.apk
#
# 依赖（可用环境变量覆盖）:
#   ANDROID_JAR  android-34 的 android.jar
#   D8_JAR       build-tools 里的 d8.jar
#   aapt / zipalign / apksigner 需在 PATH 里
#   JDK 8+（javac 用 -source 8 -target 8 编译）
#
#   可通过 KS_FILE、KS_ALIAS、KS_PASS 指定自己的签名配置
#
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
TARGET="${1:-}"

case "$TARGET" in
  cos)
    APP="$ROOT/cos"
    MAIN_REL="src/com/cos/chat/MainActivity.java"
    OUT="${OUT:-$ROOT/cos.apk}"
    ;;
  coss)
    APP="$ROOT/coss"
    MAIN_REL="src/com/coss/group/MainActivity.java"
    OUT="${OUT:-$ROOT/coss.apk}"
    ;;
  *)
    echo "用法: $0 cos|coss" >&2
    exit 1
    ;;
esac

# ---------- 工具定位 ----------
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
BUILD_TOOLS="${SDK_ROOT:+$SDK_ROOT/build-tools/34.0.0}"
ANDROID_JAR="${ANDROID_JAR:-${SDK_ROOT:+$SDK_ROOT/platforms/android-34/android.jar}}"
D8_JAR="${D8_JAR:-${BUILD_TOOLS:+$BUILD_TOOLS/lib/d8.jar}}"
if [[ -n "$BUILD_TOOLS" ]]; then
  export PATH="$BUILD_TOOLS:$PATH"
fi

[ -f "$ANDROID_JAR" ] || { echo "找不到 android.jar，请设置 ANDROID_JAR" >&2; exit 1; }
[ -f "$D8_JAR" ]      || { echo "找不到 d8.jar，请设置 D8_JAR" >&2; exit 1; }

# javac 对中文字面量敏感：LANG 为空会编坏字符串常量
export LANG="${LANG:-C.UTF-8}"
export LC_ALL="${LC_ALL:-C.UTF-8}"

if [[ -z "${KS_FILE:-}" ]]; then
  DEBUG_KEY_DIR="${DEBUG_KEY_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/cos-android}"
  mkdir -p "$DEBUG_KEY_DIR"
  KS_FILE="$DEBUG_KEY_DIR/debug.jks"
  KS_ALIAS=androiddebugkey
  KS_PASS=android
  if [[ ! -f "$KS_FILE" ]]; then
    keytool -genkeypair -keystore "$KS_FILE" -storetype JKS \
      -storepass "$KS_PASS" -keypass "$KS_PASS" -alias "$KS_ALIAS" \
      -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug' -noprompt
  fi
else
  : "${KS_ALIAS:?请设置 KS_ALIAS}"
  : "${KS_PASS:?请设置 KS_PASS}"
fi
export KS_PASS
KS_FILE="$(realpath "$KS_FILE")"
OUT="$(realpath -m "$OUT")"

cd "$APP"
echo "== 构建 $TARGET =="
echo "   android.jar: $ANDROID_JAR"
echo "   d8.jar     : $D8_JAR"

rm -rf build
mkdir -p build/classes build/dex

# 1) 编译 Java。保留参数名，避免 JDK 21 生成的匿名类参数在 Build Tools 34 的 D8 中触发空指针。
javac -parameters -encoding UTF-8 -source 8 -target 8 -nowarn \
      -classpath "$ANDROID_JAR" \
      -sourcepath "src:$ROOT/common/src" \
      -d build/classes "$MAIN_REL"

# 2) 生成 R.java 并一起编译（目前代码只用 android.R，保留这一步以防以后加资源）
aapt package --auto-add-overlay -f -m -M AndroidManifest.xml -S res -S "$ROOT/common/res" -I "$ANDROID_JAR" \
      -J build/classes -F build/unsigned.apk
for f in $(find build/classes -name 'R.java'); do
  javac -encoding UTF-8 -source 8 -target 8 -nowarn \
        -classpath "$ANDROID_JAR" -d build/classes "$f"
done

# 3) dex
find build/classes -name '*.class' > build/classlist.txt
java -cp "$D8_JAR" com.android.tools.r8.D8 --min-api 23 --lib "$ANDROID_JAR" \
     --output build/dex $(cat build/classlist.txt)

# 4) 把 classes.dex 塞进 APK（必须用 DEFLATED，否则部分 ROM 装不上）
python3 - "$APP" <<'PY'
import sys, os, zipfile, shutil
app = sys.argv[1]
src = os.path.join(app, 'build', 'unsigned.apk')
dst = os.path.join(app, 'build', 'withdex.apk')
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(os.path.join(app, 'build', 'dex', 'classes.dex'), 'classes.dex')
PY

# 5) 对齐 + 签名
zipalign -f 4 build/withdex.apk build/aligned.apk
apksigner sign --ks "$KS_FILE" --ks-pass env:KS_PASS --ks-key-alias "$KS_ALIAS" \
      --out "$OUT" build/aligned.apk

echo "== 完成: $OUT =="
aapt dump badging "$OUT" | sed -n '1s/ platformBuild.*//p'
apksigner verify --print-certs "$OUT" | sed -n '1,3p'
