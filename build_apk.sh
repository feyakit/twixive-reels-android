#!/usr/bin/env bash
set -euo pipefail

# Builds a signed debug APK using Android SDK tools directly (no Maven/Gradle downloads required).
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
BUILD_TOOLS_VER="${BUILD_TOOLS_VER:-35.0.0}"
PLATFORM_VER="${PLATFORM_VER:-android-35}"

BT="${SDK_DIR}/build-tools/${BUILD_TOOLS_VER}"
ANDROID_JAR="${SDK_DIR}/platforms/${PLATFORM_VER}/android.jar"

if [[ ! -f "${ANDROID_JAR}" ]]; then
  echo "ERROR: ${ANDROID_JAR} not found. Set ANDROID_HOME and PLATFORM_VER." >&2
  exit 1
fi
if [[ ! -x "${BT}/aapt2" ]]; then
  echo "ERROR: ${BT}/aapt2 not found. Set BUILD_TOOLS_VER." >&2
  exit 1
fi

OUT="${PROJECT_DIR}/build"
rm -rf "${OUT}"
mkdir -p "${OUT}/compiled_res" "${OUT}/gen" "${OUT}/classes" "${OUT}/dex" "${OUT}/apk"

echo "[1/6] Compiling resources with aapt2..."
"${BT}/aapt2" compile --dir "${PROJECT_DIR}/app/src/main/res" -o "${OUT}/compiled_res.zip"

echo "[2/6] Linking resources and generating R.java..."
"${BT}/aapt2" link \
  -I "${ANDROID_JAR}" \
  --manifest "${PROJECT_DIR}/app/src/main/AndroidManifest.xml" \
  -A "${PROJECT_DIR}/app/src/main/assets" \
  --java "${OUT}/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 35 \
  --version-code 1 \
  --version-name "1.0.0" \
  -o "${OUT}/apk/unsigned.apk" \
  "${OUT}/compiled_res.zip"

echo "[3/6] Compiling Java sources..."
find "${PROJECT_DIR}/app/src/main/java" "${OUT}/gen" -name '*.java' > "${OUT}/sources.txt"
javac --release 17 \
  -encoding UTF-8 \
  -classpath "${ANDROID_JAR}" \
  -d "${OUT}/classes" \
  @"${OUT}/sources.txt"

echo "[4/6] Converting bytecode to DEX with d8..."
find "${OUT}/classes" -name '*.class' > "${OUT}/classes.txt"
"${BT}/d8" \
  --lib "${ANDROID_JAR}" \
  --min-api 24 \
  --output "${OUT}/dex" \
  $(cat "${OUT}/classes.txt")

echo "[5/6] Adding classes.dex and aligning APK..."
zip -j -u "${OUT}/apk/unsigned.apk" "${OUT}/dex/classes.dex"
"${BT}/zipalign" -f -p 4 "${OUT}/apk/unsigned.apk" "${OUT}/apk/aligned.apk"

echo "[6/6] Signing debug APK..."
KEYSTORE="${OUT}/debug.keystore"
keytool -genkeypair -v \
  -keystore "${KEYSTORE}" \
  -storepass android \
  -keypass android \
  -alias androiddebugkey \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -dname "CN=Android Debug,O=Personal,C=US" >/dev/null 2>&1

APK_OUT="${OUT}/TwiXiveReels-debug.apk"
"${BT}/apksigner" sign \
  --ks "${KEYSTORE}" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "${APK_OUT}" \
  "${OUT}/apk/aligned.apk"

echo ""
echo "DONE: ${APK_OUT}"
ls -lh "${APK_OUT}"
