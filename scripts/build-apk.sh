#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK" || ! -d "$SDK" ]]; then
  echo "ERROR: ANDROID_HOME / ANDROID_SDK_ROOT is not set or does not exist." >&2
  exit 1
fi

BUILD_TOOLS="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1)"
PLATFORM_JAR="$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1)"

if [[ -z "$BUILD_TOOLS" || -z "$PLATFORM_JAR" ]]; then
  echo "ERROR: Missing build-tools or android.jar under $SDK" >&2
  exit 1
fi

echo "Using build-tools: $BUILD_TOOLS"
echo "Using platform:    $PLATFORM_JAR"

OUT="$ROOT_DIR/dist"
WORK="$ROOT_DIR/build/apk-work"
KEYSTORE="${GANLU_KEYSTORE:-$ROOT_DIR/build/ganlu-debug.jks}"

rm -rf "$WORK"
mkdir -p "$OUT" "$WORK/gen" "$WORK/classes" "$WORK/dex"

# 1. Compile XML resources
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT_DIR/app/src/main/res" -o "$WORK/res.zip"

# 2. Link resources & generate R.java
"$BUILD_TOOLS/aapt2" link \
  -I "$PLATFORM_JAR" \
  --manifest "$ROOT_DIR/app/src/main/AndroidManifest.xml" \
  --java "$WORK/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "${GANLU_VERSION_CODE:-1}" \
  --version-name "${GANLU_VERSION_NAME:-0.1.0}" \
  -o "$WORK/unaligned.apk" \
  "$WORK/res.zip"

# 3. Compile Java sources
find "$WORK/gen" "$ROOT_DIR/app/src/main/java" -name "*.java" > "$WORK/sources.txt"
javac --release 11 -encoding UTF-8 -Xlint:deprecation -cp "$PLATFORM_JAR" -d "$WORK/classes" @"$WORK/sources.txt"

# 4. Convert .class -> classes.dex
CLASS_FILES=()
while IFS= read -r -d '' f; do
  CLASS_FILES+=("$f")
done < <(find "$WORK/classes" -name "*.class" -print0)

"$BUILD_TOOLS/d8" \
  --min-api 26 \
  --lib "$PLATFORM_JAR" \
  --output "$WORK/dex" \
  "${CLASS_FILES[@]}"

# 5. Add classes.dex into APK
(cd "$WORK/dex" && zip -q "../unaligned.apk" classes.dex)

# 6. Align APK
"$BUILD_TOOLS/zipalign" -f -p 4 "$WORK/unaligned.apk" "$WORK/aligned.apk"

# 7. Sign APK (reuse keystore so iterative adb/pm install -r never conflicts)
if [[ ! -f "$KEYSTORE" ]]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass ganlu123 -keypass ganlu123 \
    -alias ganlu -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Ganlu,OU=Personal,O=qianxunslimg,L=CN,S=CN,C=CN" >/dev/null 2>&1
fi

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:ganlu123 \
  --key-pass pass:ganlu123 \
  --ks-key-alias ganlu \
  --out "$OUT/ganlu.apk" \
  "$WORK/aligned.apk"

"$BUILD_TOOLS/apksigner" verify "$OUT/ganlu.apk"
ls -lh "$OUT/ganlu.apk"
