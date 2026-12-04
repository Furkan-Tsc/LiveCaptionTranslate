#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/javac" ]]; then
  JDK_BIN="$JAVA_HOME/bin"
elif command -v javac >/dev/null 2>&1; then
  JDK_BIN="$(dirname "$(readlink -f "$(command -v javac)")")"
else
  echo "Error: JDK 17+ not found. Set JAVA_HOME or install JDK 17+." >&2
  exit 1
fi

JAVAC="$JDK_BIN/javac"
JAR="$JDK_BIN/jar"
KEYTOOL="$JDK_BIN/keytool"

ANDROID_SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$ANDROID_SDK" || ! -d "$ANDROID_SDK/platforms" ]]; then
  echo "Error: Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
  exit 1
fi

PLATFORM_DIR="$(find "$ANDROID_SDK/platforms" -maxdepth 1 -mindepth 1 -type d -name 'android-*' | sort -V | tail -n 1)"
if [[ -z "$PLATFORM_DIR" || ! -f "$PLATFORM_DIR/android.jar" ]]; then
  echo "Error: Android SDK platform (android.jar) not found in $ANDROID_SDK/platforms." >&2
  exit 1
fi
ANDROID_JAR="$PLATFORM_DIR/android.jar"

BUILD_TOOLS_DIR="$(find "$ANDROID_SDK/build-tools" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1)"
if [[ -z "$BUILD_TOOLS_DIR" || ! -x "$BUILD_TOOLS_DIR/aapt2" ]]; then
  echo "Error: Android build-tools not found in $ANDROID_SDK/build-tools." >&2
  exit 1
fi

AAPT2="$BUILD_TOOLS_DIR/aapt2"
D8="$BUILD_TOOLS_DIR/d8"
ZIPALIGN="$BUILD_TOOLS_DIR/zipalign"
APKSIGNER="$BUILD_TOOLS_DIR/apksigner"

echo "Using JDK: $JDK_BIN"
echo "Using Platform: $(basename "$PLATFORM_DIR")"
echo "Using Build-Tools: $(basename "$BUILD_TOOLS_DIR")"

BUILD_DIR="$ROOT/build"
STUBS_OUT="$BUILD_DIR/stubs"
GEN_OUT="$BUILD_DIR/gen"
CLASSES_OUT="$BUILD_DIR/classes"
DEX_OUT="$BUILD_DIR/dex"

rm -rf "$BUILD_DIR"
mkdir -p "$STUBS_OUT" "$GEN_OUT" "$CLASSES_OUT" "$DEX_OUT"

KEYSTORE="${KEYSTORE_PATH:-$BUILD_DIR/debug.keystore}"
STORE_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-livecaptiontr}"
KEY_PASS="${KEY_PASS:-android}"

if [[ ! -f "$KEYSTORE" ]]; then
  echo "Generating signing keystore at $KEYSTORE..."
  "$KEYTOOL" -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass "$STORE_PASS" \
    -alias "$KEY_ALIAS" \
    -keypass "$KEY_PASS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=LiveCaptionTranslate,O=OpenSource,C=US"
fi

echo "1. Compiling Xposed stubs..."
mapfile -t STUB_FILES < <(find "$ROOT/xposed-stubs" -name '*.java')
"$JAVAC" -source 17 -target 17 -encoding UTF-8 -classpath "$ANDROID_JAR" -d "$STUBS_OUT" "${STUB_FILES[@]}"
STUBS_JAR="$BUILD_DIR/xposed_stubs.jar"
"$JAR" cf "$STUBS_JAR" -C "$STUBS_OUT" .

echo "2. Compiling resources..."
RES_ZIP="$BUILD_DIR/res.zip"
"$AAPT2" compile --dir "$ROOT/res" -o "$RES_ZIP"

echo "3. Linking base APK..."
UNSIGNED_BASE="$BUILD_DIR/unsigned_base.apk"
"$AAPT2" link -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -A "$ROOT/assets" \
  --java "$GEN_OUT" \
  -o "$UNSIGNED_BASE" \
  "$RES_ZIP"

echo "4. Compiling app Java sources..."
mapfile -t SRC_FILES < <(find "$ROOT/src" "$GEN_OUT" -name '*.java')
"$JAVAC" -source 17 -target 17 -encoding UTF-8 -classpath "$ANDROID_JAR:$STUBS_JAR" -d "$CLASSES_OUT" "${SRC_FILES[@]}"

echo "5. Running d8..."
mapfile -t CLASS_FILES < <(find "$CLASSES_OUT" -name '*.class')
"$D8" --min-api 33 --lib "$ANDROID_JAR" --output "$DEX_OUT" "${CLASS_FILES[@]}"

echo "6. Packaging classes.dex into APK..."
UNSIGNED_APK="$BUILD_DIR/unsigned.apk"
cp "$UNSIGNED_BASE" "$UNSIGNED_APK"
(cd "$DEX_OUT" && zip -q "$UNSIGNED_APK" classes.dex)

echo "7. Aligning APK..."
ALIGNED_APK="$BUILD_DIR/aligned.apk"
"$ZIPALIGN" -f -p 4 "$UNSIGNED_APK" "$ALIGNED_APK"

echo "8. Signing APK..."
OUT_APK="$BUILD_DIR/LiveCaptionTranslate.apk"
"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$STORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --key-pass "pass:$KEY_PASS" \
  --out "$OUT_APK" \
  "$ALIGNED_APK"

"$APKSIGNER" verify --print-certs "$OUT_APK"
echo "SUCCESS: Built $OUT_APK"
