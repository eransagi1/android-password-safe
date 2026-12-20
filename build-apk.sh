#!/bin/bash
# Manual APK build (no Gradle / no network needed):
# aapt2 compile+link -> javac -> d8 -> zipalign -> apksigner
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/android-toolchain/jdk17}"
SDK="${ANDROID_HOME:-$HOME/workspace/android-toolchain/sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"

rm -rf build
mkdir -p build/res build/gen build/classes build/dex

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip

echo "== aapt2 link =="
"$BT/aapt2" link \
  -o build/app-unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 30 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name 1.0 \
  build/res.zip

echo "== javac =="
find app/src/main/java build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 --release 11 \
  -cp "$ANDROID_JAR" \
  -d build/classes @build/sources.txt

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 30 --output build/dex \
  $(find build/classes -name '*.class')

echo "== package =="
cd build
zip -q app-unsigned.apk -j dex/classes.dex
cd ..
"$BT/zipalign" -f 4 build/app-unsigned.apk build/app-aligned.apk

echo "== sign =="
"$BT/apksigner" sign \
  --ks debug.keystore \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out password-vault.apk \
  build/app-aligned.apk

"$BT/apksigner" verify --verbose password-vault.apk
ls -lh password-vault.apk
echo "BUILD OK"
