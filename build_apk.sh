#!/usr/bin/env bash
set -euo pipefail

# Builds a signed APK using Android SDK tools directly (no Maven/Gradle downloads required).
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
BUILD_TOOLS_VER="${BUILD_TOOLS_VER:-35.0.0}"
PLATFORM_VER="${PLATFORM_VER:-android-35}"

VERSION_NAME="${VERSION_NAME:-1.0.0}"
VERSION_CODE="${VERSION_CODE:-1}"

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

echo "[2/6] Linking resources and generating R.java (v${VERSION_NAME}, code ${VERSION_CODE})..."
"${BT}/aapt2" link \
  -I "${ANDROID_JAR}" \
  --manifest "${PROJECT_DIR}/app/src/main/AndroidManifest.xml" \
  -A "${PROJECT_DIR}/app/src/main/assets" \
  --java "${OUT}/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 35 \
  --version-code "${VERSION_CODE}" \
  --version-name "${VERSION_NAME}" \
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

echo "[6/6] Signing APK..."
if [[ -n "${ANDROID_KEYSTORE_BASE64:-}" ]]; then
  echo "Using persistent keystore from ANDROID_KEYSTORE_BASE64 secret."
  KEYSTORE="${OUT}/release.keystore"
  echo "${ANDROID_KEYSTORE_BASE64}" | base64 -d > "${KEYSTORE}"
  KS_PASS="${ANDROID_KEYSTORE_PASS:?ANDROID_KEYSTORE_PASS is required when using ANDROID_KEYSTORE_BASE64}"
  KEY_PASS="${ANDROID_KEY_PASS:-${KS_PASS}}"
  KEY_ALIAS="${ANDROID_KEY_ALIAS:-release}"
elif [[ -n "${KEYSTORE_PATH:-}" && -f "${KEYSTORE_PATH}" ]]; then
  echo "Using keystore at ${KEYSTORE_PATH}."
  KEYSTORE="${KEYSTORE_PATH}"
  KS_PASS="${ANDROID_KEYSTORE_PASS:-android}"
  KEY_PASS="${ANDROID_KEY_PASS:-${KS_PASS}}"
  KEY_ALIAS="${ANDROID_KEY_ALIAS:-androiddebugkey}"
else
  echo "WARNING: No persistent keystore configured. Generating temporary debug keystore."
  echo "         (Configure ANDROID_KEYSTORE_BASE64 in GitHub Secrets for seamless in-app upgrades.)"
  KEYSTORE="${OUT}/debug.keystore"
  KS_PASS="android"
  KEY_PASS="android"
  KEY_ALIAS="androiddebugkey"
  keytool -genkeypair -v \
    -keystore "${KEYSTORE}" \
    -storepass "${KS_PASS}" \
    -keypass "${KEY_PASS}" \
    -alias "${KEY_ALIAS}" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=Android Debug,O=Personal,C=US" >/dev/null 2>&1
fi

APK_OUT="${OUT}/TwiXiveReels-v${VERSION_NAME}.apk"
"${BT}/apksigner" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias "${KEY_ALIAS}" \
  --ks-pass "pass:${KS_PASS}" \
  --key-pass "pass:${KEY_PASS}" \
  --out "${APK_OUT}" \
  "${OUT}/apk/aligned.apk"

echo ""
echo "DONE: ${APK_OUT}"
ls -lh "${APK_OUT}"
