#!/bin/sh
# Builds a KernelSU module zip from the release APK: ./ksu/build.sh
set -e
cd "$(dirname "$0")/.."
APK=$(ls app/build/outputs/apk/release/app-release*.apk 2>/dev/null | head -n1)
[ -n "$APK" ] && [ -f "$APK" ] || { echo "Önce derle: ./gradlew assembleRelease"; exit 1; }
OUT=build/ksu
rm -rf "$OUT"
mkdir -p "$OUT/system/system_ext/priv-app/Wave" "$OUT/system/system_ext/etc/permissions"
cp ksu/module.prop ksu/sepolicy.rule "$OUT/"
cp "$APK" "$OUT/system/system_ext/priv-app/Wave/Wave.apk"
cp app/privapp-permissions-com.android.wave.xml "$OUT/system/system_ext/etc/permissions/"
rm -f Wave-KernelSU.zip
(cd "$OUT" && zip -qr ../../Wave-KernelSU.zip .)
echo "Hazır: $(pwd)/Wave-KernelSU.zip"
